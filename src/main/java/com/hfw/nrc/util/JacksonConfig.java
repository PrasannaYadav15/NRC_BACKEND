package com.hfw.nrc.util;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.module.SimpleModule;

/**
 * Registers SafeStringDeserializer for every String field on every
 * @RequestBody across the whole application - Spring Boot auto-detects
 * Module beans and wires them into the shared ObjectMapper, so this needs no
 * per-controller/per-DTO changes to take effect everywhere (security audit
 * finding, CWE-20 - "entire application, wherever we are adding").
 */
@Configuration
public class JacksonConfig {

	@Bean
	public SimpleModule safeStringModule() {
		SimpleModule module = new SimpleModule("SafeStringModule");
		module.addDeserializer(String.class, new SafeStringDeserializer());
		return module;
	}
}
