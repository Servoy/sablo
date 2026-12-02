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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/**
 * Unit tests for {@link CurrentWindow}, the thread local with the currently active window.
 */
@SuppressWarnings("nls")
public class CurrentWindowTest
{
	private final IWebsocketSession session = mock(IWebsocketSession.class);
	private final WebsocketSessionKey sessionKey = new WebsocketSessionKey("http-session", 3);
	private final IWindow window = mock(IWindow.class);
	private final IWindow other = mock(IWindow.class);

	// other tests (that run on the same thread) can leave a window behind in the thread local; start clean and put that one back afterwards
	private IWindow windowLeftBehindByOtherTests;

	@BeforeEach
	public void setUp()
	{
		when(session.getSessionKey()).thenReturn(sessionKey);
		when(window.getSession()).thenReturn(session);
		when(other.getSession()).thenReturn(session);
		windowLeftBehindByOtherTests = CurrentWindow.set(null);
	}

	@AfterEach
	public void tearDown()
	{
		CurrentWindow.set(windowLeftBehindByOtherTests);
	}

	@Test
	public void shouldFailToGetWhenNoWindowIsSet()
	{
		assertFalse(CurrentWindow.exists());
		assertNull(CurrentWindow.safeGet());
		assertThrows(IllegalStateException.class, CurrentWindow::get);
	}

	@Test
	public void shouldSetWindowAndReturnThePreviousOne()
	{
		assertNull(CurrentWindow.set(window));
		assertSame(window, CurrentWindow.set(other));

		assertTrue(CurrentWindow.exists());
		assertSame(other, CurrentWindow.get());
		assertSame(other, CurrentWindow.safeGet());
	}

	@Test
	public void shouldPutSessionKeyInLoggingContextAndRemoveItWhenCleared()
	{
		CurrentWindow.set(window);
		assertEquals(sessionKey.toString(), MDC.get("sessionkey"));

		CurrentWindow.set(null);

		assertFalse(CurrentWindow.exists());
		assertNull(MDC.get("sessionkey"));
	}

	@Test
	public void shouldRunForWindowAndRestoreThePreviousWindow()
	{
		CurrentWindow.set(other);

		CurrentWindow.runForWindow(window, () -> assertSame(window, CurrentWindow.get()));

		assertSame(other, CurrentWindow.get());
	}

	@Test
	public void shouldRestoreWindowWhenRunnableFails()
	{
		assertThrows(IllegalStateException.class, () -> CurrentWindow.runForWindow(window, () -> {
			throw new IllegalStateException("expected by the test");
		}));

		assertFalse(CurrentWindow.exists());
	}

	@Test
	public void shouldCallForWindowAndReturnTheValue() throws Exception
	{
		CurrentWindow.set(other);

		String result = CurrentWindow.callForWindow(window, () -> {
			assertSame(window, CurrentWindow.get());
			return "result";
		});

		assertEquals("result", result);
		assertSame(other, CurrentWindow.get());
	}

	@Test
	public void shouldRestoreWindowWhenCallableFails()
	{
		assertThrows(IOException.class, () -> CurrentWindow.callForWindow(window, () -> {
			throw new IOException("expected by the test");
		}));

		assertFalse(CurrentWindow.exists());
	}
}
