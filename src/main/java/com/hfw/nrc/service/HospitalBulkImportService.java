package com.hfw.nrc.service;

import java.io.InputStream;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hfw.nrc.domain.Hospital;
import com.hfw.nrc.domain.HospitalDetail;
import com.hfw.nrc.domain.NrcUser;
import com.hfw.nrc.domain.Unit;
import com.hfw.nrc.domain.Ward;
import com.hfw.nrc.dto.BulkImportPlanEntry;
import com.hfw.nrc.dto.BulkImportResultEntry;
import com.hfw.nrc.repository.HospitalDetailRepository;
import com.hfw.nrc.repository.HospitalRepository;
import com.hfw.nrc.repository.NrcUserRepository;
import com.hfw.nrc.repository.UnitRepository;
import com.hfw.nrc.repository.WardRepository;
import com.hfw.nrc.util.PasswordCompat;

/**
 * One-time reconciliation of nr.hospital/nr.nrc_users against the
 * "144 Talukas and 39 District list.xlsx" master-data update (2026-12-09).
 * Reads src/main/resources/bulk_import_plan.json - a pre-computed plan
 * (district/taluka name matching, Vijayanagara split, multi-location-
 * district disambiguation already resolved offline; see that reconciliation
 * work) - and for each entry: UPDATE regenerates an existing hospital's
 * name/username/password in place (same h_id, so every past patient record
 * stays linked), CREATE registers a brand-new hospital (mirrors
 * HospitalAdminService#saveHospital's unit/ward/hospital_details seeding),
 * DEACTIVATE disables a hospital's login only (is_active=0) for a
 * district/taluka no longer in the new master list - no data is deleted.
 * Meant to be run once via the admin-only endpoint that calls #run, not a
 * permanent feature.
 */
@Service
public class HospitalBulkImportService {

	@Autowired private HospitalRepository hospitalRepository;
	@Autowired private UnitRepository unitRepository;
	@Autowired private WardRepository wardRepository;
	@Autowired private NrcUserRepository nrcUserRepository;
	@Autowired private HospitalDetailRepository hospitalDetailRepository;
	@Autowired private PasswordCompat passwordCompat;

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final String PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789@#$%";
	/** Same pattern HospitalAdminService#computeNextSequence uses - one shared running sequence across DISTRICT/TALUKA/PHC/CHC alike. */
	private static final Pattern HCODE_SEQ_PATTERN = Pattern.compile("^[DT]NRC-(\\d+)$", Pattern.CASE_INSENSITIVE);

	private String generatePassword() {
		StringBuilder sb = new StringBuilder(12);
		for (int i = 0; i < 12; i++) {
			sb.append(PASSWORD_CHARS.charAt(RANDOM.nextInt(PASSWORD_CHARS.length())));
		}
		return sb.toString();
	}

	@Transactional
	public List<BulkImportResultEntry> run() throws Exception {
		ObjectMapper mapper = new ObjectMapper();
		List<BulkImportPlanEntry> plan;
		try (InputStream in = new ClassPathResource("bulk_import_plan.json").getInputStream()) {
			plan = mapper.readValue(in, mapper.getTypeFactory().constructCollectionType(List.class, BulkImportPlanEntry.class));
		}

		// One shared global running sequence, same convention as
		// HospitalAdminService#computeNextSequence - seeded from whatever's
		// already in the DB (untouched/deactivated hospitals keep their old
		// hCode and still count), then incremented for every UPDATE/CREATE
		// hospital this run touches.
		int maxSeq = 0;
		for (Hospital h : hospitalRepository.findAll()) {
			if (h.getHCode() == null) { continue; }
			Matcher m = HCODE_SEQ_PATTERN.matcher(h.getHCode().trim());
			if (m.matches()) { maxSeq = Math.max(maxSeq, Integer.parseInt(m.group(1))); }
		}
		AtomicInteger seqCounter = new AtomicInteger(maxSeq);

		List<BulkImportResultEntry> results = new ArrayList<>();

		for (BulkImportPlanEntry entry : plan) {
			if ("DEACTIVATE".equals(entry.getAction())) {
				nrcUserRepository.findFirstByHospitalId(entry.getExistingHId()).ifPresent(u -> {
					u.setActive(false);
					nrcUserRepository.save(u);
				});
				continue;
			}

			String prefix = "TALUKA".equals(entry.getType()) ? "T" : "D";
			String hCode = prefix + "NRC-" + seqCounter.incrementAndGet();
			String username = entry.getUsernameSlug();
			String plaintextPassword = generatePassword();
			Timestamp now = new Timestamp(System.currentTimeMillis());

			int hId;
			if ("UPDATE".equals(entry.getAction())) {
				Hospital h = hospitalRepository.findById(entry.getExistingHId())
						.orElseThrow(() -> new IllegalStateException("Hospital not found: " + entry.getExistingHId()));
				h.setHCode(hCode);
				h.setName(entry.getName());
				h.setNameShort(entry.getName());
				h.setDistrictId(entry.getDistrictId());
				h.setTalukaId(entry.getTalukaId());
				h.setPhcId(null);
				h.setChcId(null);
				h.setHospitalLevel("TALUKA".equals(entry.getType()) ? "TALUKA" : "DISTRICT");
				h.setLastUpdatedOn(now);
				hospitalRepository.save(h);
				hId = h.getHId();
			} else {
				Hospital h = new Hospital();
				h.setHCode(hCode);
				h.setName(entry.getName());
				h.setNameShort(entry.getName());
				h.setDistrictId(entry.getDistrictId());
				h.setTalukaId(entry.getTalukaId());
				h.setHospitalLevel("TALUKA".equals(entry.getType()) ? "TALUKA" : "DISTRICT");
				h.setCreatedOn(now);
				hospitalRepository.save(h);
				Hospital saved = hospitalRepository.findLatestHospital().orElseThrow();
				hId = saved.getHId();
				seedDefaults(hId, now);
			}

			NrcUser user = nrcUserRepository.findFirstByHospitalId(hId).orElse(null);
			if (user == null) {
				user = new NrcUser();
				hospitalRepository.findById(hId).ifPresent(user::setHospital);
				user.setCreatedOn(now);
				user.setRole("HOSPITAL_USER");
			}
			user.setUserId(username);
			user.setPassword(passwordCompat.rehash(plaintextPassword));
			user.setActive(true);
			user.setMustChangePassword(true);
			user.setFailedAttempts(0);
			user.setLockUntil(null);
			nrcUserRepository.save(user);

			BulkImportResultEntry result = new BulkImportResultEntry();
			result.setHId(hId);
			result.setAction(entry.getAction());
			result.setName(entry.getName());
			result.setUsername(username);
			result.setPlaintextPassword(plaintextPassword);
			result.setDistrictId(entry.getDistrictId());
			result.setTalukaId(entry.getTalukaId());
			results.add(result);
		}

		return results;
	}

	/** Mirrors HospitalAdminService#saveHospital's default seeding for a brand-new hospital. */
	private void seedDefaults(int hId, Timestamp timestamp) {
		Unit unit1 = new Unit(); unit1.setUnit("Unit A"); unit1.setDescription("Unit A"); unit1.setCreatedOn(timestamp); unit1.setHId(hId);
		Unit unit2 = new Unit(); unit2.setUnit("Unit B"); unit2.setDescription("Unit B"); unit2.setCreatedOn(timestamp); unit2.setHId(hId);
		Unit unit3 = new Unit(); unit3.setUnit("Unit C"); unit3.setDescription("Unit C"); unit3.setCreatedOn(timestamp); unit3.setHId(hId);
		unitRepository.saveAll(List.of(unit1, unit2, unit3));

		Ward ward1 = new Ward(); ward1.setWard("SAM Ward"); ward1.setDescription("SAM Ward"); ward1.setCreatedOn(timestamp); ward1.setHId(hId);
		Ward ward2 = new Ward(); ward2.setWard("PICU Ward"); ward2.setDescription("PICU Ward"); ward2.setCreatedOn(timestamp); ward2.setHId(hId);
		Ward ward3 = new Ward(); ward3.setWard("COVID Ward"); ward3.setDescription("COVID Ward"); ward3.setCreatedOn(timestamp); ward3.setHId(hId);
		Ward ward4 = new Ward(); ward4.setWard("SARI Ward"); ward4.setDescription("SARI Ward"); ward4.setCreatedOn(timestamp); ward4.setHId(hId);
		Ward ward5 = new Ward(); ward5.setWard("Others"); ward5.setDescription("Others"); ward5.setCreatedOn(timestamp); ward5.setHId(hId);
		wardRepository.saveAll(List.of(ward1, ward2, ward3, ward4, ward5));

		HospitalDetail detail = new HospitalDetail();
		detail.setCreatedOn(timestamp);
		Calendar cal = new GregorianCalendar();
		detail.setMonth(cal.get(Calendar.MONTH) + 1);
		detail.setYear(cal.get(Calendar.YEAR));
		detail.setHrTypeId(25);
		detail.setValue(0);
		hospitalRepository.findById(hId).ifPresent(detail::setHospital);
		nrcUserRepository.findFirstUser().ifPresent(detail::setCreatedBy);
		hospitalDetailRepository.save(detail);
	}
}
