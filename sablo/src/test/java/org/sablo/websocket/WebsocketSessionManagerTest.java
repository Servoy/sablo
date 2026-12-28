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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.sablo.eventthread.IEventDispatcher;

import jakarta.servlet.http.HttpSession;
import jakarta.websocket.CloseReason;

/**
 * Unit tests for {@link WebsocketSessionManager}. Everything in that class is static (the session map, the factories, the pinger thread and the thread pool that
 * expires sessions), so these tests<br/>
 * <ul>
 * <li>use an own http session id and endpoint type per test, and remove every session they created again in {@link #tearDown()};</li>
 * <li>never call {@link WebsocketSessionManager#destroy()}, that would stop the pinger and the thread pool for the rest of the JVM;</li>
 * <li>wait for the asynchronous expiring of sessions with latches (never with sleeps).</li>
 * </ul>
 */
@SuppressWarnings("nls")
@Timeout(60)
public class WebsocketSessionManagerTest
{
	private static final AtomicInteger UNIQUE = new AtomicInteger();

	private final List<WebsocketSessionKey> keysToRemove = new CopyOnWriteArrayList<>();
	private final List<IWebsocketSession> createdByFactory = new ArrayList<>();

	private String endpointType;
	private IWindow windowLeftBehindByOtherTests;

	@BeforeEach
	public void setUp()
	{
		windowLeftBehindByOtherTests = CurrentWindow.set(null);
		endpointType = "manager-test-type-" + UNIQUE.incrementAndGet();
	}

	@AfterEach
	public void tearDown()
	{
		CurrentWindow.set(null);
		for (WebsocketSessionKey key : keysToRemove)
		{
			WebsocketSessionManager.removeSession(key);
		}
		CurrentWindow.set(windowLeftBehindByOtherTests);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// helpers

	/** An http session whose attributes really are stored (the manager keeps its counters in there). */
	private static HttpSession httpSession(String id)
	{
		java.util.Map<String, Object> attributes = new ConcurrentHashMap<>();
		HttpSession http = mock(HttpSession.class);
		when(http.getId()).thenReturn(id);
		when(http.getAttribute(anyString())).thenAnswer(invocation -> attributes.get(invocation.<String> getArgument(0)));
		doAnswer(invocation -> {
			attributes.put(invocation.getArgument(0), invocation.getArgument(1));
			return null;
		}).when(http).setAttribute(anyString(), any());
		return http;
	}

	private static HttpSession newHttpSession()
	{
		return httpSession("manager-http-" + UNIQUE.incrementAndGet());
	}

	private IWebsocketSessionFactory registerFactory() throws Exception
	{
		IWebsocketSessionFactory factory = mock(IWebsocketSessionFactory.class);
		doAnswer(invocation -> {
			WebsocketSessionKey key = invocation.getArgument(0);
			IWebsocketSession created = mock(IWebsocketSession.class);
			doReturn(key).when(created).getSessionKey();
			when(created.isValid()).thenReturn(Boolean.TRUE);
			createdByFactory.add(created);
			keysToRemove.add(key);
			return created;
		}).when(factory).createSession(any());
		WebsocketSessionManager.setWebsocketSessionFactory(endpointType, factory);
		return factory;
	}

	private IWebsocketSession create(HttpSession http, int clientnr) throws Exception
	{
		return WebsocketSessionManager.getOrCreateSession(endpointType, http, clientnr, true);
	}

	/** A session that is registered directly in the manager (without a factory). */
	private IWebsocketSession managedSession(HttpSession http, int clientnr, boolean inactive)
	{
		IWebsocketSession managed = mock(IWebsocketSession.class);
		WebsocketSessionKey key = new WebsocketSessionKey(http.getId(), clientnr);
		doReturn(key).when(managed).getSessionKey();
		when(managed.isValid()).thenReturn(Boolean.TRUE);
		when(managed.checkForWindowActivity()).thenReturn(Boolean.valueOf(inactive));
		keysToRemove.add(key);
		WebsocketSessionManager.addSession(managed);
		return managed;
	}

	private static Disposehandler disposeHandlerOf(IWebsocketSession session)
	{
		ArgumentCaptor<Disposehandler> captor = ArgumentCaptor.forClass(Disposehandler.class);
		verify(session).addDisposehandler(captor.capture());
		return captor.getValue();
	}

	private static void await(CountDownLatch latch) throws InterruptedException
	{
		assertTrue(latch.await(20, TimeUnit.SECONDS), "timed out waiting for the manager");
	}

	private static CountDownLatch countDownOnDispose(IWebsocketSession session)
	{
		CountDownLatch latch = new CountDownLatch(1);
		doAnswer(invocation -> {
			latch.countDown();
			return null;
		}).when(session).dispose();
		return latch;
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// factories

	@Test
	public void shouldRegisterAndReturnSessionFactoriesPerEndpointType() throws Exception
	{
		assertNull(WebsocketSessionManager.getWebsocketSessionFactory(endpointType));

		IWebsocketSessionFactory factory = registerFactory();

		assertSame(factory, WebsocketSessionManager.getWebsocketSessionFactory(endpointType));
		assertNull(WebsocketSessionManager.getWebsocketSessionFactory(endpointType + "-other"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// finding and creating sessions

	@Test
	public void shouldNotCreateSessionWhenOnlyLookingForOne() throws Exception
	{
		IWebsocketSessionFactory factory = registerFactory();

		assertNull(WebsocketSessionManager.getOrCreateSession(endpointType, newHttpSession(), 7, false));
		assertNull(WebsocketSessionManager.getSession(endpointType, newHttpSession(), 7));

		verify(factory, never()).createSession(any());
	}

	@Test
	public void shouldNotCreateSessionForUnknownEndpointType() throws Exception
	{
		assertNull(create(newHttpSession(), 7)); // no factory registered for this type
	}

	@Test
	public void shouldCreateSessionThroughFactoryAndFindItAgain() throws Exception
	{
		IWebsocketSessionFactory factory = registerFactory();
		HttpSession http = newHttpSession();

		IWebsocketSession created = create(http, 7);

		assertNotNull(created);
		assertEquals(7, created.getSessionKey().getClientnr());
		verify(created).setHttpSession(http);
		assertSame(created, WebsocketSessionManager.getSession(endpointType, http, 7));
		assertSame(created, create(http, 7)); // a valid session is reused
		assertNull(WebsocketSessionManager.getSession(endpointType, newHttpSession(), 7)); // other http session
		assertNull(WebsocketSessionManager.getSession(endpointType, http, 8)); // other client
		verify(factory, times(1)).createSession(any());
	}

	@Test
	public void shouldReturnNullWhenFactoryReturnsNoSession() throws Exception
	{
		IWebsocketSessionFactory factory = mock(IWebsocketSessionFactory.class);
		WebsocketSessionManager.setWebsocketSessionFactory(endpointType, factory);

		assertNull(create(newHttpSession(), 7));
	}

	@Test
	public void shouldPassFailureOfFactoryToCaller() throws Exception
	{
		IWebsocketSessionFactory factory = mock(IWebsocketSessionFactory.class);
		doThrow(new IllegalStateException("expected by the test")).when(factory).createSession(any());
		WebsocketSessionManager.setWebsocketSessionFactory(endpointType, factory);
		HttpSession http = newHttpSession();

		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> create(http, 7));

		// the lock for creating sessions was released: a next attempt does not block
		assertNull(WebsocketSessionManager.getOrCreateSession(endpointType, http, 7, false));
	}

	@Test
	public void shouldGenerateIncreasingClientNumbersForNewClients() throws Exception
	{
		registerFactory();
		HttpSession http = newHttpSession();

		IWebsocketSession first = create(http, -1);
		IWebsocketSession second = create(http, -1);

		assertNotSame(first, second);
		assertTrue(first.getSessionKey().getClientnr() >= 1);
		assertTrue(second.getSessionKey().getClientnr() > first.getSessionKey().getClientnr());
	}

	@Test
	public void shouldGiveNewNumberWhenGivenClientNumberIsNotNewerThanTheLastOne() throws Exception
	{
		registerFactory();
		HttpSession http = newHttpSession();
		create(http, 7); // now 7 is the last number that was handed out

		IWebsocketSession older = create(http, 3);

		assertTrue(older.getSessionKey().getClientnr() > 7);
	}

	@Test
	public void shouldReplaceSessionThatIsNoLongerValid() throws Exception
	{
		IWebsocketSessionFactory factory = registerFactory();
		HttpSession http = newHttpSession();
		IWebsocketSession first = create(http, 7);
		when(first.isValid()).thenReturn(Boolean.FALSE);

		IWebsocketSession second = create(http, 7);

		assertNotSame(first, second);
		verify(factory, times(2)).createSession(any());
		assertNull(WebsocketSessionManager.getOrCreateSession(endpointType, http, 7, false)); // looking only does not return invalid sessions
	}

	@Test
	public void shouldReturnNullFromGetSessionWhenTheLookupFails()
	{
		assertNull(WebsocketSessionManager.getSession(endpointType, null, 1)); // no http session: only logged
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// the http session of the websocket sessions

	@Test
	public void shouldInvalidateHttpSessionWhenTheLastSessionIsDisposed() throws Exception
	{
		registerFactory();
		HttpSession http = newHttpSession();
		HttpSessionDisposeListener listener = mock(HttpSessionDisposeListener.class);
		http.setAttribute(HttpSessionDisposeListener.DISPOSE_LISTENER_KEY, listener);
		IWebsocketSession session = create(http, 7);

		disposeHandlerOf(session).disposed();

		verify(listener).goingToBeDisposed(); // so the listener does not complain about the expected invalidate
		verify(http).invalidate();
	}

	@Test
	public void shouldStillInvalidateHttpSessionWithoutDisposeListener() throws Exception
	{
		registerFactory();
		HttpSession http = newHttpSession();
		IWebsocketSession session = create(http, 7);

		disposeHandlerOf(session).disposed();

		verify(http).invalidate();
	}

	@Test
	public void shouldKeepHttpSessionUntilAllItsSessionsAreDisposed() throws Exception
	{
		registerFactory();
		HttpSession http = newHttpSession();
		IWebsocketSession first = create(http, -1);
		IWebsocketSession second = create(http, -1);

		disposeHandlerOf(first).disposed();
		verify(http, never()).invalidate();

		disposeHandlerOf(second).disposed();
		verify(http).invalidate();
	}

	@Test
	public void shouldIgnoreFailureWhenHttpSessionWasInvalidatedAlready() throws Exception
	{
		registerFactory();
		HttpSession http = newHttpSession();
		doThrow(new IllegalStateException("expected by the test")).when(http).invalidate();
		IWebsocketSession session = create(http, 7);

		assertDoesNotThrow(() -> disposeHandlerOf(session).disposed());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// adding and removing sessions

	@Test
	public void shouldAddSessionAndDisposeItWhenItIsRemoved()
	{
		HttpSession http = newHttpSession();
		IWebsocketSession session = managedSession(http, 4, false);

		assertSame(session, WebsocketSessionManager.getSession(endpointType, http, 4));

		WebsocketSessionManager.removeSession(session.getSessionKey());

		verify(session).dispose();
		assertNull(WebsocketSessionManager.getSession(endpointType, http, 4));
	}

	@Test
	public void shouldIgnoreRemovalOfUnknownSession()
	{
		assertDoesNotThrow(() -> WebsocketSessionManager.removeSession(new WebsocketSessionKey("manager-unknown-http", 1)));
	}

	private IWindow currentWindowWithEndpoint(IWebsocketSession session, boolean hasEndpoint)
	{
		IWindow window = mock(IWindow.class);
		when(window.getSession()).thenReturn(session);
		when(window.hasEndpoint()).thenReturn(Boolean.valueOf(hasEndpoint));
		CurrentWindow.set(window);
		return window;
	}

	@Test
	public void shouldSendPendingChangesOfCurrentWindowBeforeRemovingSession() throws Exception
	{
		IWebsocketSession session = managedSession(newHttpSession(), 4, false);
		IWindow window = currentWindowWithEndpoint(session, true);

		WebsocketSessionManager.removeSession(session.getSessionKey());

		InOrder inOrder = inOrder(window, session);
		inOrder.verify(window).sendChanges();
		inOrder.verify(session).dispose();
	}

	@Test
	public void shouldNotSendChangesWhenCurrentWindowHasNoEndpoint() throws Exception
	{
		IWebsocketSession session = managedSession(newHttpSession(), 4, false);
		IWindow window = currentWindowWithEndpoint(session, false);

		WebsocketSessionManager.removeSession(session.getSessionKey());

		verify(window, never()).sendChanges();
		verify(session).dispose();
	}

	@Test
	public void shouldStillRemoveSessionWhenSendingChangesFails() throws Exception
	{
		IWebsocketSession ioFailure = managedSession(newHttpSession(), 4, false);
		IWindow window = currentWindowWithEndpoint(ioFailure, true);
		doThrow(new IOException("expected by the test")).when(window).sendChanges();

		WebsocketSessionManager.removeSession(ioFailure.getSessionKey());

		verify(ioFailure).dispose();

		IWebsocketSession runtimeFailure = managedSession(newHttpSession(), 5, false);
		doThrow(new IllegalStateException("expected by the test")).when(window).sendChanges();

		WebsocketSessionManager.removeSession(runtimeFailure.getSessionKey());

		verify(runtimeFailure).dispose();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// expiring sessions

	@Test
	public void shouldExpireInactiveSessionsOnly() throws Exception
	{
		HttpSession http = newHttpSession();
		IWebsocketSession inactive = managedSession(http, 1, true);
		IWebsocketSession active = managedSession(http, 2, false);
		CountDownLatch disposed = countDownOnDispose(inactive);
		java.util.List<String> threadNames = Collections.synchronizedList(new ArrayList<>());
		doAnswer(invocation -> {
			threadNames.add(Thread.currentThread().getName());
			return null;
		}).when(inactive).sessionExpired();

		WebsocketSessionManager.closeInactiveSessions();
		await(disposed);

		InOrder inOrder = inOrder(inactive);
		inOrder.verify(inactive).sessionExpired();
		inOrder.verify(inactive).dispose();
		verify(inactive, never()).getEventDispatcher(false); // only a forced close tries to interrupt the event thread
		assertEquals(List.of("Sablo Session closer: " + inactive.getSessionKey()), threadNames);
		assertNull(WebsocketSessionManager.getSession(endpointType, http, 1));
		assertSame(active, WebsocketSessionManager.getSession(endpointType, http, 2));
		verify(active, never()).sessionExpired();
		verify(active, never()).dispose();
	}

	@Test
	public void shouldCloseAllSessionsAndInterruptTheirEventThreads() throws Exception
	{
		HttpSession http = newHttpSession();
		IWebsocketSession first = managedSession(http, 1, false);
		IWebsocketSession second = managedSession(http, 2, false);
		IEventDispatcher dispatcher = mock(IEventDispatcher.class);
		when(first.getEventDispatcher(false)).thenReturn(dispatcher);
		CountDownLatch disposed = new CountDownLatch(2);
		doAnswer(invocation -> {
			disposed.countDown();
			return null;
		}).when(first).dispose();
		doAnswer(invocation -> {
			disposed.countDown();
			return null;
		}).when(second).dispose();

		WebsocketSessionManager.closeAllSessions();
		await(disposed);

		verify(dispatcher).interruptEventThread();
		verify(first).sessionExpired();
		verify(second).sessionExpired();
		verify(second).getEventDispatcher(false); // no dispatcher was ever created for this one: nothing to interrupt
		assertNull(WebsocketSessionManager.getSession(endpointType, http, 1));
		assertNull(WebsocketSessionManager.getSession(endpointType, http, 2));
	}

	@Test
	public void shouldKeepExpiringWhenOneSessionFails() throws Exception
	{
		HttpSession http = newHttpSession();
		IWebsocketSession failingExpire = managedSession(http, 1, true);
		IWebsocketSession failingDispose = managedSession(http, 2, true);
		doThrow(new IllegalStateException("expected by the test")).when(failingExpire).sessionExpired();
		CountDownLatch disposed = new CountDownLatch(2);
		doAnswer(invocation -> {
			disposed.countDown();
			return null;
		}).when(failingExpire).dispose();
		doAnswer(invocation -> {
			disposed.countDown();
			throw new IllegalStateException("expected by the test");
		}).when(failingDispose).dispose();

		WebsocketSessionManager.closeInactiveSessions();
		await(disposed);

		verify(failingExpire).dispose(); // a failing sessionExpired() does not skip the dispose
		verify(failingDispose).dispose(); // and a failing dispose does not stop the others
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// the pinger thread

	@Test
	@Timeout(60)
	public void shouldPingWindowsAndCloseTheOnesThatStoppedPinging() throws Exception
	{
		HttpSession http = newHttpSession();
		IWebsocketSession session = mock(IWebsocketSession.class);
		WebsocketSessionKey key = new WebsocketSessionKey(http.getId(), 1);
		doReturn(key).when(session).getSessionKey();
		when(session.shouldTest()).thenReturn(Boolean.TRUE);
		when(session.getWindowTimeout()).thenReturn(Long.valueOf(10));

		IWebsocketEndpoint staleEndpoint = mock(IWebsocketEndpoint.class);
		IWindow stale = mock(IWindow.class);
		when(stale.getLastPingTime()).thenReturn(Long.valueOf(1)); // pinged, but a very long time ago
		when(stale.getEndpoint()).thenReturn(staleEndpoint);
		CountDownLatch closed = new CountDownLatch(1);
		doAnswer(invocation -> {
			closed.countDown();
			return null;
		}).when(staleEndpoint).closeSession(any(CloseReason.class));

		IWebsocketEndpoint freshEndpoint = mock(IWebsocketEndpoint.class);
		IWindow fresh = mock(IWindow.class);
		when(fresh.getLastPingTime()).thenReturn(Long.valueOf(0)); // never pinged yet: it gets a ping
		when(fresh.getEndpoint()).thenReturn(freshEndpoint);
		CountDownLatch pinged = new CountDownLatch(1);
		doAnswer(invocation -> {
			pinged.countDown();
			return null;
		}).when(freshEndpoint).sendText("P");

		IWebsocketEndpoint brokenEndpoint = mock(IWebsocketEndpoint.class);
		IWindow broken = mock(IWindow.class);
		when(broken.getEndpoint()).thenReturn(brokenEndpoint);
		doThrow(new IOException("expected by the test")).when(brokenEndpoint).sendText("P"); // failing windows are skipped

		doReturn(List.of(broken, stale, fresh)).when(session).getWindows();
		keysToRemove.add(key);
		WebsocketSessionManager.addSession(session);

		await(closed); // the pinger runs every 4 seconds
		await(pinged);

		verify(staleEndpoint).closeSession(any(CloseReason.class));
		verify(staleEndpoint, never()).sendText("P");
		verify(freshEndpoint, never()).closeSession(any(CloseReason.class));
	}

	// SVY-21998: the http session id is a bearer credential, only its first 7 chars (like WebsocketSessionKey#toString) may be logged

	@Test
	public void shouldLogOnlyThePrefixOfTheHttpSessionIdWhenNoDisposeListenerIsFound() throws Exception
	{
		registerFactory();
		String sessionId = "HTTP-SESSION-ID-MARKER-" + UNIQUE.incrementAndGet();
		HttpSession http = httpSession(sessionId);
		IWebsocketSession session = create(http, 7);

		try (LogCapture capture = new LogCapture(WebsocketSessionManager.class.getCanonicalName()))
		{
			disposeHandlerOf(session).disposed();

			assertEquals(1, capture.messages().size());
			assertTrue(capture.messages().get(0).contains("No HttpSessionDisposeListener found"));
			assertTrue(capture.messages().get(0).contains("http session " + sessionId.substring(0, 7) + " when"));
			assertFalse(capture.messages().get(0).contains("MARKER"));
		}
	}
}
