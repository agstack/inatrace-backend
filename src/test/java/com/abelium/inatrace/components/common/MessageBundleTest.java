package com.abelium.inatrace.components.common;

import com.abelium.inatrace.types.Language;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Every {@link Language} has its own message bundle with exactly the English keys.
 *
 * <p>The message source falls back to the JVM locale's bundle when a language's bundle or key is
 * missing, so an export would quietly come out in English (or whatever the server runs in) instead
 * of failing. Reading the files directly is the only place that gap shows.
 */
class MessageBundleTest {

	@Test
	void everyLanguageHasABundleWithEveryEnglishKey() throws IOException {
		Set<String> english = keys(Language.EN);
		for (Language language : Language.values()) {
			assertEquals(english, keys(language), "the " + language + " bundle must have exactly the English keys");
		}
	}

	private Set<String> keys(Language language) throws IOException {
		String resource = "/i18n/messages_" + language.name().toLowerCase(Locale.ROOT) + ".properties";
		Properties bundle = new Properties();
		try (InputStream input = getClass().getResourceAsStream(resource)) {
			assertNotNull(input, "missing message bundle " + resource);
			bundle.load(input); // Keys are ASCII, so the bundle's encoding does not matter here.
		}
		return new TreeSet<>(bundle.stringPropertyNames());
	}
}
