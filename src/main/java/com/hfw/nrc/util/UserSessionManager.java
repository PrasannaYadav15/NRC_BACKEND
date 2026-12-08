package com.hfw.nrc.util;

import org.springframework.stereotype.Component;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ported verbatim (logic-wise) from com.hfw.kabhi.util.UserSessionManager,
 * per explicit request to match KABHI's change-password module exactly -
 * previously deliberately NOT ported (see JwtRequestFilter's old javadoc),
 * now added back in.
 *
 * SECURITY AUDIT FIX (Finding #8, "Concurrent Login"): MAX_SESSIONS tightened
 * from KABHI's 2 to 1 - the audit's own screenshot showed 3 simultaneous
 * browser windows active on the same ADMIN account as the vulnerability
 * being demonstrated, so any tolerance for concurrency was flagged, not just
 * an unbounded number. Logging in anywhere now immediately invalidates every
 * other active session for that account.
 */
@Component
public class UserSessionManager {

	private final Map<String, List<String>> userSessions = new ConcurrentHashMap<>();

	private final Set<String> validTokens = ConcurrentHashMap.newKeySet();

	private static final int MAX_SESSIONS = 1;

	public synchronized void addSession(String userId, String newToken) {
		List<String> tokens = userSessions.computeIfAbsent(userId, k -> new ArrayList<>());

		if (tokens.size() >= MAX_SESSIONS) {
			String tokenToRemove = tokens.remove(0);
			validTokens.remove(tokenToRemove);
		}

		tokens.add(newToken);
		validTokens.add(newToken);
	}

	public boolean isTokenValid(String token) {
		return validTokens.contains(token);
	}

	/** Revokes every active session for this user - used after an admin
	 * credential reset, where the user is about to be forced to a fresh login
	 * anyway, so nothing needs to survive. */
	public synchronized void invalidateAllSessions(String userId) {
		List<String> tokens = userSessions.remove(userId);
		if (tokens != null) {
			tokens.forEach(validTokens::remove);
		}
	}

	/** Revokes every OTHER active session for this user, keeping keepToken
	 * valid - used after a self-service password change, where the user
	 * stays logged in on the device/tab they just changed it from (per spec:
	 * success popup + redirect, not a forced re-login) while any stolen/old
	 * token elsewhere stops working immediately. */
	public synchronized void invalidateOtherSessions(String userId, String keepToken) {
		List<String> tokens = userSessions.get(userId);
		if (tokens == null) {
			return;
		}
		for (String t : new ArrayList<>(tokens)) {
			if (!t.equals(keepToken)) {
				tokens.remove(t);
				validTokens.remove(t);
			}
		}
	}
}
