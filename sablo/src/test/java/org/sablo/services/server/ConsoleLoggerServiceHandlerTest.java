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

package org.sablo.services.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sablo.websocket.IWebsocketSession;

/**
 * Unit tests for {@link ConsoleLoggerServiceHandler} (SVY-21998): text from the browser must not be able to forge log lines.
 */
@SuppressWarnings("nls")
public class ConsoleLoggerServiceHandlerTest
{
	private LogCapture capture;
	private ConsoleLoggerServiceHandler handler;

	@BeforeEach
	public void setUp()
	{
		capture = new LogCapture("org.sablo.BrowserConsole");
		handler = new ConsoleLoggerServiceHandler(mock(IWebsocketSession.class));
	}

	@AfterEach
	public void tearDown()
	{
		capture.close();
	}

	private static JSONObject message(String text)
	{
		return new JSONObject().put("message", text);
	}

	private static void assertNoLineBreak(String logged)
	{
		assertFalse(logged.contains("\r"), "contains CR: " + logged);
		assertFalse(logged.contains("\n"), "contains LF: " + logged);
	}

	// sanitizeForLog

	@Test
	public void shouldReturnNullForNull()
	{
		assertNull(ConsoleLoggerServiceHandler.sanitizeForLog(null));
	}

	@Test
	public void shouldLeavePlainTextAndTabUnchanged()
	{
		String text = "plain text\twith tab";
		assertSame(text, ConsoleLoggerServiceHandler.sanitizeForLog(text));
	}

	@Test
	public void shouldEscapeLineBreaks()
	{
		assertEquals("a\\rb", ConsoleLoggerServiceHandler.sanitizeForLog("a\rb"));
		assertEquals("a\\nb", ConsoleLoggerServiceHandler.sanitizeForLog("a\nb"));
		assertEquals("a\\r\\nb", ConsoleLoggerServiceHandler.sanitizeForLog("a\r\nb"));
	}

	@Test
	public void shouldEscapeOtherControlCharactersAsUnicode()
	{
		assertEquals("a\\u0000b", ConsoleLoggerServiceHandler.sanitizeForLog("a\u0000b"));
		assertEquals("\\u001b[0m", ConsoleLoggerServiceHandler.sanitizeForLog("\u001b[0m"));
		assertEquals("\\u007f", ConsoleLoggerServiceHandler.sanitizeForLog("\u007f"));
	}

	// executeMethod

	@Test
	public void shouldNeutraliseLineBreaksInEveryLevel() throws Exception
	{
		String forged = "real message\r\n2026-01-01 ERROR forged line\nsecond";
		for (String level : new String[] { "error", "warn", "info", "debug" })
		{
			assertNull(handler.executeMethod(level, message(forged)));
		}

		assertEquals(4, capture.messages().size());
		for (String logged : capture.messages())
		{
			assertNoLineBreak(logged);
			assertEquals("real message\\r\\n2026-01-01 ERROR forged line\\nsecond", logged);
		}
		assertEquals(java.util.List.of("ERROR", "WARN", "INFO", "DEBUG"), capture.levels());
	}

	@Test
	public void shouldNeutraliseLineBreaksInUnknownMethodName() throws Exception
	{
		handler.executeMethod("evil\r\nFORGED", message("x"));

		assertEquals(1, capture.messages().size());
		assertNoLineBreak(capture.messages().get(0));
		assertEquals("Method not implemented: 'evil\\r\\nFORGED'", capture.messages().get(0));
		assertEquals("WARN", capture.levels().get(0));
	}

	@Test
	public void shouldLogNormalTextUnchanged() throws Exception
	{
		handler.executeMethod("info", message("Just a normal message: 100% fine, {braces} 'quotes'"));

		assertEquals(java.util.List.of("Just a normal message: 100% fine, {braces} 'quotes'"), capture.messages());
	}

	@Test
	public void shouldSanitiseTheResultOfGetInformationMessage() throws Exception
	{
		ConsoleLoggerServiceHandler subclass = new ConsoleLoggerServiceHandler(mock(IWebsocketSession.class))
		{
			@Override
			protected String getInformationMessage(String message)
			{
				return "[client 1]\r\n" + message;
			}
		};

		subclass.executeMethod("error", message("text"));

		assertEquals(java.util.List.of("[client 1]\\r\\ntext"), capture.messages());
	}

	@Test
	public void shouldStillSuppressRepeatedIdenticalWarning() throws Exception
	{
		handler.executeMethod("warn", message("same\r\nwarning"));
		handler.executeMethod("warn", message("same\r\nwarning"));
		assertEquals(1, capture.messages().size());

		handler.executeMethod("warn", message("other warning"));
		assertEquals(2, capture.messages().size());

		handler.executeMethod("warn", message("same\r\nwarning"));
		assertEquals(3, capture.messages().size());
		assertTrue(capture.messages().stream().noneMatch(m -> m.contains("\r") || m.contains("\n")));
	}
}
