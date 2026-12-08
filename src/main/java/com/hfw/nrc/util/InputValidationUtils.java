package com.hfw.nrc.util;

import java.util.regex.Pattern;

/**
 * Centralized input-validation helpers - added per the security audit's
 * "Improper input validation" finding (RCHO Name field accepted
 * '&lt;script&gt;alert(1)&lt;/script&gt;' and arbitrary garbage with zero
 * validation; Hospital Edit's Email Id field accepted
 * '&amp;*()_)(*&amp;^%$#@!#$%^&amp;*()*&amp;^%$#@$%^&amp;*' as a valid
 * "email"). Angular's default template interpolation already escapes HTML
 * on display (confirmed: the stored payload rendered as inert literal text,
 * not an executing script), but storing unvalidated/unsanitized free text at
 * all is still the real defect - any future [innerHTML] binding, report
 * export, or downstream consumer of this same DB value would have no such
 * protection. Fixing it at the point of entry, not just at the point of
 * display.
 */
public final class InputValidationUtils {

	private InputValidationUtils() {
	}

	private static final Pattern EMAIL_PATTERN =
			Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

	// Letters (incl. common Indian-name diacritics), spaces, and the
	// punctuation real names/titles actually use (Dr., O'Brien, District-Name) -
	// explicitly excludes '<', '>', and other HTML/script-injection characters.
	private static final Pattern SAFE_NAME_PATTERN =
			Pattern.compile("^[A-Za-z0-9 .,'()/-]{1,150}$");

	public static boolean isValidEmail(String value) {
		return value != null && EMAIL_PATTERN.matcher(value.trim()).matches();
	}

	/** Blank/null is allowed where the field itself is optional - callers check that separately. */
	public static boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	public static boolean isSafeName(String value) {
		return value != null && SAFE_NAME_PATTERN.matcher(value.trim()).matches();
	}
}
