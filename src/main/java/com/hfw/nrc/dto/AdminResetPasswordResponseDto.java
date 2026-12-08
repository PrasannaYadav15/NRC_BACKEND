package com.hfw.nrc.dto;

/** Mirrors KABHI_BACKEND's SecurityController#adminResetPassword response shape. */
public class AdminResetPasswordResponseDto implements AbstractModel {

	private String userId;
	private String temporaryPassword;

	public String getUserId() { return userId; }
	public void setUserId(String userId) { this.userId = userId; }

	public String getTemporaryPassword() { return temporaryPassword; }
	public void setTemporaryPassword(String temporaryPassword) { this.temporaryPassword = temporaryPassword; }
}
