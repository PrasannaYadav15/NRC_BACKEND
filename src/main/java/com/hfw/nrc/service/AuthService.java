package com.hfw.nrc.service;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.stereotype.Service;

import com.hfw.nrc.domain.NrcLoginAudit;
import com.hfw.nrc.domain.NrcUser;
import com.hfw.nrc.dto.AbstractResponse;
import com.hfw.nrc.dto.ChangePasswordRequestModel;
import com.hfw.nrc.dto.AdminResetPasswordResponseDto;
import com.hfw.nrc.dto.LockedUserRecordDto;
import com.hfw.nrc.dto.LoginResponse;
import com.hfw.nrc.repository.NrcLoginAuditRepository;
import com.hfw.nrc.repository.NrcUserRepository;
import com.hfw.nrc.util.CaptchaService;
import com.hfw.nrc.util.JwtTokenGenerator;
import com.hfw.nrc.util.PasswordCompat;
import com.hfw.nrc.util.UserSessionManager;

/**
 * Single login path for both roles - see plan's "Recommendation on
 * login/role ceremony": nrc_users is one table (unlike KABHI's single-table
 * + roleId switch, but still just one table), so there is no admin-table
 * lookup to try first. Sources: nrcadmin's AdminService#loginUser +
 * nrcapp's NRCUserServiceImpl#loginNRCUser (both authenticate this same
 * table with the same EncodeUtil scheme).
 *
 * changePassword() and the 30-day rotation check in login() are ported from
 * KABHI_BACKEND's SecurityController#changePassword / KabhiUsersController's
 * validateWebUser, per explicit request to match that module exactly -
 * adapted to this app's AbstractResponse/HTTP-200-always contract instead of
 * KABHI's raw HTTP-status-per-case style (a locked-in NRC_BACKEND
 * convention, not a KABHI feature to deviate from).
 */
@Service
public class AuthService {

	private static final int MAX_FAILED_ATTEMPTS = 5;
	private static final long LOCK_DURATION_MS = 15 * 60_000L; // 15 minutes, matches KABHI

	private static final int CHANGE_PWD_MAX_ATTEMPTS = 3;
	private static final int CHANGE_PWD_LOCK_MINUTES = 30;
	private static final int MIN_PASSWORD_LENGTH = 8;

	@Autowired
	private NrcUserRepository nrcUserRepository;

	@Autowired
	private PasswordCompat passwordCompat;

	@Autowired
	private JwtTokenGenerator jwtTokenGenerator;

	@Autowired
	private CaptchaService captchaService;

	@Autowired
	private NrcLoginAuditRepository loginAuditRepository;

	@Autowired
	private UserSessionManager sessionManager;

	/**
	 * Captcha + account-lockout hardening added on top of the original
	 * login flow, modeled on KABHI_BACKEND's KabhiUsersController#validateWebUser
	 * (5 failed attempts -> 15 minute lock, captcha checked before the
	 * password). ipAddress may be null (e.g. a direct unit-style call) -
	 * only used for the audit trail, never for auth decisions.
	 */
	public LoginResponse login(String username, String password, String captchaId, String captchaAnswer, String ipAddress) {
		if (!captchaService.verify(captchaId, captchaAnswer)) {
			throw new BadCredentialsException("Incorrect captcha, please try again");
		}

		NrcUser user = nrcUserRepository.findByUserId(username);
		if (user == null) {
			audit(null, username, "LOGIN_FAILURE", ipAddress);
			throw new BadCredentialsException("Invalid username or password");
		}
		if (!user.isActive()) {
			throw new DisabledException("This account has been deactivated");
		}
		if (user.getLockUntil() != null && user.getLockUntil().getTime() > System.currentTimeMillis()) {
			audit(user.getuId(), username, "LOCKOUT", ipAddress);
			throw new LockedException("Account locked due to repeated failed attempts. Try again after "
					+ (user.getLockUntil().getTime() - System.currentTimeMillis()) / 60_000 + " more minute(s).");
		}

		if (!passwordCompat.matches(password, user.getPassword())) {
			user.setFailedAttempts(user.getFailedAttempts() + 1);
			if (user.getFailedAttempts() >= MAX_FAILED_ATTEMPTS) {
				user.setLockUntil(new Timestamp(System.currentTimeMillis() + LOCK_DURATION_MS));
			}
			nrcUserRepository.save(user);
			audit(user.getuId(), username, "LOGIN_FAILURE", ipAddress);
			throw new BadCredentialsException("Invalid username or password");
		}

		// Legacy accounts silently migrate to bcrypt on next successful login -
		// zero manual data migration, zero behavior change for the user.
		if (passwordCompat.isLegacy(user.getPassword())) {
			user.setPassword(passwordCompat.rehash(password));
		}
		user.setFailedAttempts(0);
		user.setLockUntil(null);
		user.setLastLoggedIn(new Timestamp(System.currentTimeMillis()));
		user.setLastLoginIp(ipAddress);
		nrcUserRepository.save(user);
		audit(user.getuId(), username, "LOGIN_SUCCESS", ipAddress);

		// 30-day password rotation reminder (no MFA configured for this app,
		// so calendar-based rotation applies), ported from KABHI_BACKEND
		// verbatim. Baseline is passwordChangedAt, falling back to
		// createdOn for accounts that predate this feature. Day 30+
		// force-enables the same mustChangePassword gate an admin reset
		// uses; day 20-29 only sets a dismissible reminder flag, never
		// blocks anything.
		boolean passwordExpiryReminder = false;
		int passwordExpiryDaysLeft = -1;
		Timestamp pwdBaseline = user.getPasswordChangedAt();
		if (pwdBaseline == null && user.getCreatedOn() != null) {
			pwdBaseline = user.getCreatedOn();
		}
		if (pwdBaseline != null) {
			long ageDays = ChronoUnit.DAYS.between(pwdBaseline.toLocalDateTime(), java.time.LocalDateTime.now());
			if (ageDays >= 30 && !user.isMustChangePassword()) {
				user.setMustChangePassword(true);
				nrcUserRepository.save(user);
			} else if (ageDays >= 20) {
				passwordExpiryReminder = true;
				passwordExpiryDaysLeft = (int) Math.max(0, 30 - ageDays);
			}
		}

		String role = user.getRole() != null ? user.getRole() : "HOSPITAL_USER";
		String token = jwtTokenGenerator.generateToken(user.getuId(), user.getUserId(), role, user.getHospitalId());
		sessionManager.addSession(user.getUserId(), token);

		return new LoginResponse(token, user.getUserId(), role, user.getHospitalId(), user.getuId(),
				user.isMustChangePassword(), passwordExpiryReminder, passwordExpiryDaysLeft);
	}

	/** No server-side session to invalidate (stateless JWT, same as KABHI) - just records the event and a timestamp. */
	public void logout(Integer userId, String username, String ipAddress) {
		if (userId != null) {
			nrcUserRepository.findById(userId).ifPresent(u -> {
				u.setLastLogoutOn(new Timestamp(System.currentTimeMillis()));
				nrcUserRepository.save(u);
			});
		}
		audit(userId, username, "LOGOUT", ipAddress);
	}

	private void audit(Integer uId, String userId, String eventType, String ipAddress) {
		NrcLoginAudit entry = new NrcLoginAudit();
		entry.setuId(uId);
		entry.setUserId(userId);
		entry.setEventType(eventType);
		entry.setIpAddress(ipAddress);
		entry.setEventOn(new Timestamp(System.currentTimeMillis()));
		loginAuditRepository.save(entry);
	}

	private boolean meetsPasswordRules(String pwd) {
		if (pwd == null || pwd.length() < MIN_PASSWORD_LENGTH || pwd.length() > 72) {
			return false;
		}
		boolean hasLetter = pwd.chars().anyMatch(Character::isLetter);
		boolean hasDigit = pwd.chars().anyMatch(Character::isDigit);
		return hasLetter && hasDigit;
	}

	/**
	 * Ported from nrcapp.service.NRCUserServiceImpl#changePassword, then
	 * rewritten to match KABHI_BACKEND's SecurityController#changePassword
	 * exactly per explicit request: change-password-specific lockout (3
	 * attempts/30 min, separate from the login lockout), password rules
	 * (8+ chars, letter+digit), new != old password, new == confirm,
	 * reuse-check against the last 2 password hashes, history shift,
	 * selective session invalidation, and audit logging - all surfaced
	 * through this app's AbstractResponse/HTTP-200-always contract instead
	 * of KABHI's HTTP-status-per-case responses.
	 */
	public AbstractResponse changePassword(ChangePasswordRequestModel cpReqModel, String currentToken, String ipAddress) {
		AbstractResponse res = new AbstractResponse();

		if (cpReqModel.getUserId() == null || cpReqModel.getUserId().isEmpty()) {
			res.setErrorCode("1");
			res.setErrorMessage("User id not provided");
			return res;
		}

		NrcUser user = nrcUserRepository.findByUserId(cpReqModel.getUserId());
		if (user == null) {
			res.setErrorCode("1");
			res.setErrorMessage("Invalid Old password provided");
			return res;
		}

		// Change-password lockout check (separate from the login lockout).
		if (user.getChangePwdLockUntil() != null && user.getChangePwdLockUntil().getTime() > System.currentTimeMillis()) {
			audit(user.getuId(), user.getUserId(), "PWD_CHANGE_FAILURE", ipAddress);
			long minutesLeft = (user.getChangePwdLockUntil().getTime() - System.currentTimeMillis()) / 60_000;
			res.setErrorCode("1");
			res.setErrorMessage("Too many incorrect attempts. Please try again after " + minutesLeft
					+ " more minute(s), or contact your administrator.");
			return res;
		}

		if (!passwordCompat.matches(cpReqModel.getOldPassword(), user.getPassword())) {
			return failChangeAttempt(user, "Current password is incorrect", ipAddress);
		}

		String newPassword = cpReqModel.getNewPassword();
		String confirmPassword = cpReqModel.getConfirmPassword();

		if (confirmPassword != null && !newPassword.equals(confirmPassword)) {
			res.setErrorCode("1");
			res.setErrorMessage("New password and confirm password do not match");
			return res;
		}
		if (newPassword != null && newPassword.equals(cpReqModel.getOldPassword())) {
			res.setErrorCode("1");
			res.setErrorMessage("New password must be different from your current password");
			return res;
		}
		if (!meetsPasswordRules(newPassword)) {
			res.setErrorCode("1");
			res.setErrorMessage("Password must be at least " + MIN_PASSWORD_LENGTH
					+ " characters and include both letters and numbers");
			return res;
		}
		// Reuse check against last 2 passwords (hashes only - never compared/stored in plaintext).
		if ((user.getPrevPasswordHash1() != null && passwordCompat.matches(newPassword, user.getPrevPasswordHash1()))
				|| (user.getPrevPasswordHash2() != null && passwordCompat.matches(newPassword, user.getPrevPasswordHash2()))) {
			res.setErrorCode("1");
			res.setErrorMessage("You cannot reuse a recent password");
			return res;
		}

		// Shift history: current -> prev1, old prev1 -> prev2.
		user.setPrevPasswordHash2(user.getPrevPasswordHash1());
		user.setPrevPasswordHash1(user.getPassword());
		user.setPassword(passwordCompat.rehash(newPassword));
		user.setPasswordChangedAt(new Timestamp(System.currentTimeMillis()));
		user.setMustChangePassword(false);
		user.setChangePwdFailedAttempts(0);
		user.setChangePwdLockUntil(null);
		nrcUserRepository.save(user);

		// Revoke every OTHER active session (e.g. a stolen old token) but
		// keep this one alive - the user stays logged in and is redirected
		// straight to the dashboard, not forced through a fresh login.
		sessionManager.invalidateOtherSessions(user.getUserId(), currentToken);

		audit(user.getuId(), user.getUserId(), "PWD_CHANGE_SUCCESS", ipAddress);
		res.setErrorCode("0");
		res.setSuccessMessage("Password changed successfully for the user id: " + user.getUserId());
		return res;
	}

	private AbstractResponse failChangeAttempt(NrcUser user, String message, String ipAddress) {
		AbstractResponse res = new AbstractResponse();
		int attempts = user.getChangePwdFailedAttempts() + 1;
		user.setChangePwdFailedAttempts(attempts);
		boolean justLocked = attempts >= CHANGE_PWD_MAX_ATTEMPTS;
		if (justLocked) {
			user.setChangePwdLockUntil(new Timestamp(System.currentTimeMillis() + CHANGE_PWD_LOCK_MINUTES * 60_000L));
		}
		nrcUserRepository.save(user);
		audit(user.getuId(), user.getUserId(), justLocked ? "PWD_CHANGE_LOCKOUT" : "PWD_CHANGE_FAILURE", ipAddress);

		res.setErrorCode("1");
		if (justLocked) {
			res.setErrorMessage("Too many incorrect attempts. Your account is temporarily locked for "
					+ CHANGE_PWD_LOCK_MINUTES + " minutes, or contact your administrator.");
		} else {
			res.setErrorMessage(message);
		}
		return res;
	}

	/** Admin "locked/must-change users" list - mirrors KABHI_BACKEND's SecurityController#getLockedUsers. */
	public List<LockedUserRecordDto> getLockedUsers() {
		List<LockedUserRecordDto> rows = new ArrayList<>();
		long now = System.currentTimeMillis();
		for (NrcUser u : nrcUserRepository.findAll()) {
			boolean loginLocked = u.getLockUntil() != null && u.getLockUntil().getTime() > now;
			boolean changePwdLocked = u.getChangePwdLockUntil() != null && u.getChangePwdLockUntil().getTime() > now;
			boolean mustChange = u.isMustChangePassword();
			if (!loginLocked && !changePwdLocked && !mustChange) {
				continue;
			}
			LockedUserRecordDto row = new LockedUserRecordDto();
			row.setUserId(u.getUserId());
			row.setRole(u.getRole());
			row.setHospitalId(u.getHospitalId());
			row.setLoginLocked(loginLocked);
			row.setChangePwdLocked(changePwdLocked);
			row.setMustChangePassword(mustChange);
			rows.add(row);
		}
		return rows;
	}

	/**
	 * Admin credential reset - mirrors KABHI_BACKEND's
	 * SecurityController#adminResetPassword: generates a random temp
	 * password, forces the user to change it next login, invalidates every
	 * active session (nothing needs to survive - the user is about to be
	 * forced to a fresh login anyway).
	 */
	public AdminResetPasswordResponseDto adminResetPassword(String userId) {
		NrcUser user = nrcUserRepository.findByUserId(userId);
		if (user == null) {
			return null;
		}

		String tempPassword = generateTempPassword();

		user.setPrevPasswordHash2(user.getPrevPasswordHash1());
		user.setPrevPasswordHash1(user.getPassword());
		user.setPassword(passwordCompat.rehash(tempPassword));
		user.setMustChangePassword(true);
		user.setPasswordChangedAt(new Timestamp(System.currentTimeMillis()));
		user.setFailedAttempts(0);
		user.setLockUntil(null);
		user.setChangePwdFailedAttempts(0);
		user.setChangePwdLockUntil(null);
		nrcUserRepository.save(user);

		sessionManager.invalidateAllSessions(user.getUserId());
		audit(user.getuId(), user.getUserId(), "ADMIN_PASSWORD_RESET", null);

		AdminResetPasswordResponseDto dto = new AdminResetPasswordResponseDto();
		dto.setUserId(user.getUserId());
		dto.setTemporaryPassword(tempPassword);
		return dto;
	}

	/** 12-char temp password: letters, digits, one symbol - always passes meetsPasswordRules(). Ported from KABHI_BACKEND verbatim. */
	private String generateTempPassword() {
		String letters = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
		String digits = "23456789";
		String symbols = "!@#%&*";
		SecureRandom rnd = new SecureRandom();
		StringBuilder sb = new StringBuilder();
		sb.append(letters.charAt(rnd.nextInt(letters.length())));
		sb.append(digits.charAt(rnd.nextInt(digits.length())));
		sb.append(symbols.charAt(rnd.nextInt(symbols.length())));
		String all = letters + digits;
		for (int i = 0; i < 9; i++) {
			sb.append(all.charAt(rnd.nextInt(all.length())));
		}
		return sb.toString();
	}
}
