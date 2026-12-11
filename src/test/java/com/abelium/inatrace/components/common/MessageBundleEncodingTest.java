package com.abelium.inatrace.components.common;

import com.abelium.inatrace.configuration.CustomLanguageConfiguration;
import com.abelium.inatrace.tools.TranslateTools;
import com.abelium.inatrace.types.Language;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Every message bundle is saved as UTF-8, and the export message source reads it as UTF-8.
 *
 * <p>Spring's {@link ResourceBundleMessageSource} reads bundles as ISO-8859-1 unless configured
 * otherwise. A bundle saved in another encoding, or a message source that stops reading UTF-8,
 * does not fail anywhere: the export labels just come out garbled ("für" becomes "fÃ¼r"). This
 * compares every key, in every {@link Language}, as the message source resolves it with the value
 * in the file decoded as UTF-8.
 *
 * <p>The JDK caches loaded bundles for the whole JVM, so this test checks only the configured
 * message source; loading the same bundles with a second charset in this JVM would reuse the first.
 */
class MessageBundleEncodingTest {

	private final ResourceBundleMessageSource messageSource = new CustomLanguageConfiguration().messageSource();

	@Test
	void everyBundleIsUtf8AndResolvesToTheTextInTheFile() throws IOException {
		List<String> mismatches = new ArrayList<>();
		for (Language language : Language.values()) {
			Properties bundle = readAsUtf8(language);
			assertFalse(bundle.isEmpty(), "the " + language + " bundle is empty");
			for (String key : new TreeSet<>(bundle.stringPropertyNames())) {
				String resolved = TranslateTools.getTranslatedValue(messageSource, key, language);
				if (!bundle.getProperty(key).equals(resolved)) {
					mismatches.add(language + " " + key + ": file \"" + bundle.getProperty(key)
							+ "\", resolved \"" + resolved + "\"");
				}
			}
		}

		assertTrue(mismatches.isEmpty(), "The message source does not return the bundle text:\n  "
				+ String.join("\n  ", mismatches));
	}

	private Properties readAsUtf8(Language language) throws IOException {
		String resource = "/i18n/messages_" + language.name().toLowerCase(Locale.ROOT) + ".properties";
		byte[] bytes;
		try (InputStream input = getClass().getResourceAsStream(resource)) {
			assertNotNull(input, "missing message bundle " + resource);
			bytes = input.readAllBytes();
		}

		String text = null;
		try {
			text = StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes))
					.toString();
		} catch (CharacterCodingException e) {
			fail(resource + " is not valid UTF-8; save it as UTF-8 (" + e + ")");
		}

		Properties bundle = new Properties();
		bundle.load(new StringReader(text));
		return bundle;
	}
}
