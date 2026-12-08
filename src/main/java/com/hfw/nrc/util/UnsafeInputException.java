package com.hfw.nrc.util;

/**
 * Thrown by SafeStringDeserializer when a request body field contains '<' or
 * '>' - security audit finding (CWE-20, Improper Input Validation): the
 * application accepted and stored arbitrary HTML/script content in free-text
 * fields across every "add"/"edit" form (RCHO Name, Admission, Follow-up,
 * Add HR, Hospital Edit, etc.) with no validation at all.
 */
public class UnsafeInputException extends RuntimeException {

	public UnsafeInputException(String fieldName) {
		super("Invalid input" + (fieldName != null ? " in field '" + fieldName + "'" : "")
				+ ": '<' and '>' characters are not allowed.");
	}
}
