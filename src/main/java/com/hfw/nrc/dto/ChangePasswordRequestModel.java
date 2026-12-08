package com.hfw.nrc.dto;

/** Ported from nrcapp.model.ChangePasswordRequestModel - request body for POST /changepassword. */
public class ChangePasswordRequestModel {

	private String userId;
	private String oldPassword;
	private String newPassword;
	// confirmPassword: server-side match check, mirrors KABHI_BACKEND's
	// SecurityController#changePassword - added per explicit request to port
	// that module's validation exactly, not just rely on the frontend's own check.
	private String confirmPassword;

	public String getUserId() { return userId; }
	public void setUserId(String userId) { this.userId = userId; }

	public String getOldPassword() { return oldPassword; }
	public void setOldPassword(String oldPassword) { this.oldPassword = oldPassword; }

	public String getNewPassword() { return newPassword; }
	public void setNewPassword(String newPassword) { this.newPassword = newPassword; }

	public String getConfirmPassword() { return confirmPassword; }
	public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
}
