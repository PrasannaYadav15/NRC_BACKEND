package com.hfw.nrc.dto;

/** One row in NrcSecurityController#lockedUsers - mirrors KABHI_BACKEND's SecurityController#getLockedUsers row shape. */
public class LockedUserRecordDto {

	private String userId;
	private String role;
	private Integer hospitalId;
	private boolean loginLocked;
	private boolean changePwdLocked;
	private boolean mustChangePassword;

	public String getUserId() { return userId; }
	public void setUserId(String userId) { this.userId = userId; }

	public String getRole() { return role; }
	public void setRole(String role) { this.role = role; }

	public Integer getHospitalId() { return hospitalId; }
	public void setHospitalId(Integer hospitalId) { this.hospitalId = hospitalId; }

	public boolean isLoginLocked() { return loginLocked; }
	public void setLoginLocked(boolean loginLocked) { this.loginLocked = loginLocked; }

	public boolean isChangePwdLocked() { return changePwdLocked; }
	public void setChangePwdLocked(boolean changePwdLocked) { this.changePwdLocked = changePwdLocked; }

	public boolean isMustChangePassword() { return mustChangePassword; }
	public void setMustChangePassword(boolean mustChangePassword) { this.mustChangePassword = mustChangePassword; }
}
