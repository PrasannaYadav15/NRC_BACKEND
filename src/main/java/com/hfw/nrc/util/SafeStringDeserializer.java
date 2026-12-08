package com.hfw.nrc.util;

import java.io.IOException;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

/**
 * Security audit finding (CWE-20, Improper Input Validation): registered
 * globally (see JacksonConfig) so EVERY String field on EVERY @RequestBody
 * across the whole application - current and future - rejects '<'/'>'
 * characters, the core HTML/script-injection vector, without needing to
 * hand-patch each individual DTO/form. Confirmed this way (rather than
 * silently stripping/escaping) because Angular's own template binding
 * already HTML-escapes on display (verified during the earlier RCHO Name
 * finding); escaping again here would double-encode legitimate values,
 * whereas rejecting outright gives a clear, immediate error instead of
 * silently mangled data.
 */
public class SafeStringDeserializer extends JsonDeserializer<String> {

	@Override
	public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
		String value = p.getValueAsString();
		String fieldName = p.currentName();

		// Password fields are exempt - they're never rendered as HTML (not an
		// XSS vector) and restricting their character set would weaken
		// password strength, which isn't what this finding is about.
		if (fieldName != null && fieldName.toLowerCase().contains("password")) {
			return value;
		}

		if (value != null && (value.indexOf('<') >= 0 || value.indexOf('>') >= 0)) {
			throw new UnsafeInputException(fieldName);
		}
		return value;
	}
}
