/*
 * Copyright (C) 2026 Servoy BV
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.sablo.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link LogSanitizer} (SVY-21998).
 */
@SuppressWarnings("nls")
public class LogSanitizerTest
{
	@Test
	public void shouldReturnNullForNull()
	{
		assertNull(LogSanitizer.sanitizeForLog(null));
		assertNull(LogSanitizer.sanitizeForLog(null, 10));
	}

	@Test
	public void shouldLeavePlainTextUnchanged()
	{
		String text = "plain text with spaces, symbols !@#$%^&*() and ünïcödé";
		assertSame(text, LogSanitizer.sanitizeForLog(text));
		assertEquals("", LogSanitizer.sanitizeForLog(""));
	}

	@Test
	public void shouldEscapeCarriageReturnAndLineFeed()
	{
		assertEquals("a\\rb", LogSanitizer.sanitizeForLog("a\rb"));
		assertEquals("a\\nb", LogSanitizer.sanitizeForLog("a\nb"));
		assertEquals("a\\r\\nb", LogSanitizer.sanitizeForLog("a\r\nb"));
		assertEquals("\\n\\n", LogSanitizer.sanitizeForLog("\n\n"));
	}

	@Test
	public void shouldEscapeOtherControlCharactersAsUnicode()
	{
		assertEquals("a\\u0000b", LogSanitizer.sanitizeForLog("a\u0000b"));
		assertEquals("\\u001b[31m", LogSanitizer.sanitizeForLog("\u001b[31m"));
		assertEquals("\\u007f", LogSanitizer.sanitizeForLog("\u007f"));
		assertEquals("\\u0085", LogSanitizer.sanitizeForLog("\u0085"));
	}

	@Test
	public void shouldKeepTab()
	{
		assertEquals("a\tb", LogSanitizer.sanitizeForLog("a\tb"));
	}

	@Test
	public void shouldNotCutTextAtOrBelowTheCap()
	{
		String atCap = "x".repeat(LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH);
		assertEquals(386, LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH);
		assertEquals(atCap, LogSanitizer.sanitizeForLog(atCap, LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH));
		assertEquals("short", LogSanitizer.sanitizeForLog("short", LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH));
	}

	@Test
	public void shouldCutTextOverTheCapAndAppendTotalLength()
	{
		String over = "x".repeat(LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH + 1);

		assertEquals("x".repeat(386) + "...(truncated, 387 chars total)", LogSanitizer.sanitizeForLog(over, LogSanitizer.MAX_LOGGED_CLIENT_MESSAGE_LENGTH));
		assertEquals("abc...(truncated, 10 chars total)", LogSanitizer.sanitizeForLog("abcdefghij", 3));
	}

	@Test
	public void shouldShortenSessionIdToTheFirstSevenCharacters()
	{
		assertEquals("ABCDEF1", LogSanitizer.shortSessionId("ABCDEF1234567890"));
		assertEquals("ABCDEF1", LogSanitizer.shortSessionId("ABCDEF1")); // exactly 7: unchanged
		assertEquals("ABC", LogSanitizer.shortSessionId("ABC"));
		assertEquals("", LogSanitizer.shortSessionId(""));
		assertNull(LogSanitizer.shortSessionId(null));
	}

	@Test
	public void shouldEscapeBeforeApplyingTheCap()
	{
		// the escaped text is what is capped: 4 chars of input become "ab" + 2 chars of escape
		assertEquals("ab\\n...(truncated, 6 chars total)", LogSanitizer.sanitizeForLog("ab\ncd", 4));
	}
}
