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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;

/**
 * Unit tests for {@link HttpSessionDisposeListener} (SVY-21998): the http session id (a bearer credential) must not be logged.
 */
@SuppressWarnings("nls")
public class HttpSessionDisposeListenerTest
{
	private static final String SESSION_ID_MARKER = "SESSION-ID-MARKER-1234";

	private LogCapture capture;
	private HttpSessionBindingEvent event;

	@BeforeEach
	public void setUp()
	{
		capture = new LogCapture(HttpSessionDisposeListener.class.getCanonicalName());
		HttpSession http = mock(HttpSession.class);
		when(http.getId()).thenReturn(SESSION_ID_MARKER);
		event = mock(HttpSessionBindingEvent.class);
		when(event.getSession()).thenReturn(http);
	}

	@AfterEach
	public void tearDown()
	{
		capture.close();
	}

	@Test
	public void shouldWarnWithOnlyTheSessionIdPrefixWhenDisposedUnexpectedly()
	{
		new HttpSessionDisposeListener().valueUnbound(event);

		assertEquals(1, capture.messages().size());
		assertEquals("WARN", capture.levels().get(0));
		assertTrue(capture.messages().get(0).contains("not expected"));
		// the first 7 chars (same as WebsocketSessionKey#toString) are logged so the session can be traced, but not the full id
		assertTrue(capture.messages().get(0).contains("Session id: " + SESSION_ID_MARKER.substring(0, 7)));
		assertFalse(capture.messages().get(0).contains(SESSION_ID_MARKER));
	}

	@Test
	public void shouldNotWarnWhenDisposeIsExpected()
	{
		HttpSessionDisposeListener listener = new HttpSessionDisposeListener();
		listener.goingToBeDisposed();

		listener.valueUnbound(event);

		assertTrue(capture.messages().isEmpty());
	}
}
