package com.hfw.nrc.web;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.hfw.nrc.dto.AbstractResponse;
import com.hfw.nrc.dto.AdminResetPasswordResponseDto;
import com.hfw.nrc.dto.LockedUserRecordDto;
import com.hfw.nrc.service.AuthService;
import com.hfw.nrc.util.SecurityUtils;

/**
 * Admin-only password-security endpoints - mirrors KABHI_BACKEND's
 * SecurityController#getLockedUsers/#adminResetPassword, ported per
 * explicit request to match that change-password module exactly. Admin
 * gating follows this codebase's existing notAdmin()/403 convention (see
 * HospitalAdminController) rather than @PreAuthorize, which isn't used
 * elsewhere in NRC_BACKEND.
 */
@RestController
@RequestMapping("/security")
public class NrcSecurityController {

	@Autowired
	private AuthService authService;

	private boolean notAdmin() {
		return SecurityUtils.currentUser() == null || !SecurityUtils.currentUser().isAdmin();
	}

	@GetMapping("/lockedUsers")
	public ResponseEntity<List<LockedUserRecordDto>> lockedUsers() {
		if (notAdmin()) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).body(null);
		}
		return ResponseEntity.ok(authService.getLockedUsers());
	}

	@PostMapping("/adminResetPassword")
	public AbstractResponse adminResetPassword(@RequestBody java.util.Map<String, String> body) {
		AbstractResponse res = new AbstractResponse();
		if (notAdmin()) {
			res.setErrorCode("1");
			res.setErrorMessage("Admin access required");
			return res;
		}

		String userId = body.get("userId");
		if (userId == null || userId.isEmpty()) {
			res.setErrorCode("1");
			res.setErrorMessage("userId is required");
			return res;
		}

		AdminResetPasswordResponseDto result = authService.adminResetPassword(userId);
		if (result == null) {
			res.setErrorCode("1");
			res.setErrorMessage("User not found");
			return res;
		}

		res.setResponseObject(result);
		res.setErrorCode("0");
		res.setSuccessMessage("Credentials reset. Share this temporary password with the user securely (e.g. by phone).");
		return res;
	}
}
