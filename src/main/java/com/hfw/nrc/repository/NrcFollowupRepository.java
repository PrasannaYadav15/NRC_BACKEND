package com.hfw.nrc.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.hfw.nrc.domain.NrcFollowup;

public interface NrcFollowupRepository extends JpaRepository<NrcFollowup, Integer> {

	List<NrcFollowup> findByCaseIdAndRecordTypeOrderByFollowupDateAsc(int caseId, String recordType);

	/**
	 * Monthly Report (NrcReportService#computeMonthlyReportDetail): every VISIT or SCHEDULE row at
	 * this hospital with followupDate in [start,end] - "Children followed up during the month"
	 * (VISIT) / "Children due for follow-up" (SCHEDULE). nrc_followup has no h_id column, joined
	 * through nrc_admission via case_id, same pattern as NrcDischargeRepository's hospital-scoped query.
	 */
	@Query(value = "select f.* from nr.nrc_followup f join nr.nrc_admission a on a.case_id = f.case_id "
			+ "where a.h_id = :hId and f.record_type = :recordType and f.followup_date between :start and :end",
			nativeQuery = true)
	List<NrcFollowup> findByHospitalAndRecordTypeAndFollowupDateBetween(@Param("hId") Integer hId,
			@Param("recordType") String recordType, @Param("start") LocalDate start, @Param("end") LocalDate end);

	/**
	 * Forecast page: VISIT-type follow-ups per calendar month in [start,end],
	 * optionally scoped to one district and/or one hospital - same case_id
	 * join as findByHospitalAndRecordTypeAndFollowupDateBetween above, plus
	 * nr.hospital for the district filter. hospitalId is how a
	 * HOSPITAL_USER's forecast is scoped to just their own hospital instead
	 * of their whole district. Each row is [year, month, count].
	 */
	@Query(value = "select year(f.followup_date) as yr, month(f.followup_date) as mo, count(*) as cnt "
			+ "from nr.nrc_followup f join nr.nrc_admission a on a.case_id = f.case_id join nr.hospital h on h.h_id = a.h_id "
			+ "where f.record_type = 'VISIT' and f.followup_date between :start and :end "
			+ "and (:districtId is null or h.district_id = :districtId) "
			+ "and (:hospitalId is null or a.h_id = :hospitalId) "
			+ "group by year(f.followup_date), month(f.followup_date)",
			nativeQuery = true)
	List<Object[]> countFollowupVisitsByMonth(@Param("districtId") Integer districtId, @Param("hospitalId") Integer hospitalId,
			@Param("start") LocalDate start, @Param("end") LocalDate end);

	/**
	 * In-Patient Care dashboard: VISIT-type follow-ups per hospital in
	 * [start,end], across every hospital in scope in one query - same
	 * case_id join as findByHospitalAndRecordTypeAndFollowupDateBetween
	 * above. Each row is [h_id, count].
	 */
	@Query(value = "select a.h_id, count(*) from nr.nrc_followup f join nr.nrc_admission a on a.case_id = f.case_id "
			+ "where a.h_id in (:hIds) and f.record_type = 'VISIT' and f.followup_date between :start and :end "
			+ "group by a.h_id",
			nativeQuery = true)
	List<Object[]> countFollowupVisitsGroupedByHospital(@Param("hIds") List<Integer> hIds,
			@Param("start") LocalDate start, @Param("end") LocalDate end);

	/**
	 * NRC Data Dashboard's "Follow-up" card: distinct patients with a VISIT in
	 * the given reporting month/year, grouped by hospital_level - same
	 * null-hospitalId-means-all-hospitals shape as NrcAdmissionRepository's
	 * countInpatientsByLevel/countDischargesByLevel. Replaces
	 * FollowupRepository#countFollowupPatientsByLevel, which queried the old
	 * nr.followup/nr.case_details pair - dead since the Stage 5 migration to
	 * this nrc_followup/nrc_admission system, so that card always read 0/
	 * stale data regardless of real follow-up visits recorded through the
	 * live app.
	 */
	@Query(value = "select h.hospital_level, count(distinct f.case_id) from nr.nrc_followup f "
			+ "inner join nr.nrc_admission a on a.case_id = f.case_id "
			+ "inner join nr.hospital h on h.h_id = a.h_id "
			+ "where f.record_type = 'VISIT' and month(f.followup_date) = :month and year(f.followup_date) = :year "
			+ "and (:hospitalId is null or a.h_id = :hospitalId) "
			+ "group by h.hospital_level", nativeQuery = true)
	List<Object[]> countFollowupPatientsByLevel(@Param("hospitalId") Integer hospitalId,
			@Param("month") Integer month, @Param("year") Integer year);
}
