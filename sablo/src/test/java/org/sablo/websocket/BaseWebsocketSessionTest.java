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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sablo.eventthread.EventDispatcher;
import org.sablo.eventthread.IEventDispatcher;
import org.sablo.services.client.SabloService;
import org.sablo.services.client.TypesRegistryService;
import org.sablo.services.server.ConsoleLoggerServiceHandler;
import org.sablo.services.server.FormServiceHandler;
import org.slf4j.MDC;

import jakarta.servlet.http.HttpSession;

/**
 * Unit tests for {@link BaseWebsocketSession}: window bookkeeping and expiry, event dispatcher creation, services, dispose and the pushing of changes.<br/>
 * The windows, client services and the event dispatcher are mocks that the session under test creates through its protected factory methods (the seams of
 * this class), so no spec providers or real websockets are needed.
 */
@SuppressWarnings("nls")
@Timeout(30)
public class BaseWebsocketSessionTest
{
	private final WebsocketSessionKey key = new WebsocketSessionKey("http-session", 5);

	private SessionUnderTest session;
	private IWindow windowLeftBehindByOtherTests;

	@BeforeEach
	public void setUp()
	{
		windowLeftBehindByOtherTests = CurrentWindow.set(null);
		session = new SessionUnderTest(key);
	}

	@AfterEach
	public void tearDown()
	{
		CurrentWindow.set(windowLeftBehindByOtherTests);
		MDC.clear();
	}

	/** A session where everything that is created is a mock (unless a test asks for the real thing). */
	private static class SessionUnderTest extends BaseWebsocketSession
	{
		final List<IWindow> createdWindows = new ArrayList<>();
		final Map<String, IClientService> createdClientServices = new LinkedHashMap<>();
		IEventDispatcher dispatcherToCreate;
		boolean useRealDispatcher;
		boolean useRealWindows;
		int onDisposeCalls;

		SessionUnderTest(WebsocketSessionKey sessionKey)
		{
			super(sessionKey);
		}

		@Override
		public Locale getLocale()
		{
			return Locale.ENGLISH;
		}

		@Override
		public String getLogInformation()
		{
			return "";
		}

		@Override
		protected IWindow createWindow(int windowNr, String windowName)
		{
			if (useRealWindows) return super.createWindow(windowNr, windowName);

			IWindow window = mock(IWindow.class);
			when(window.getNr()).thenReturn(windowNr);
			when(window.getName()).thenReturn(windowName);
			when(window.getSession()).thenReturn(this);
			when(window.hasEndpoint()).thenReturn(Boolean.TRUE);
			createdWindows.add(window);
			return window;
		}

		@Override
		protected IEventDispatcher createEventDispatcher()
		{
			return useRealDispatcher ? super.createEventDispatcher() : dispatcherToCreate;
		}

		@Override
		protected IClientService createClientService(String name)
		{
			IClientService service = mock(IClientService.class);
			when(service.getName()).thenReturn(name);
			when(service.getScriptingName()).thenReturn(name.replace("-", ""));
			createdClientServices.put(name, service);
			return service;
		}

		@Override
		protected void onDispose()
		{
			onDisposeCalls++;
		}
	}

	private IWindow windowWithoutEndpoint(int nr, String name)
	{
		IWindow window = session.getOrCreateWindow(nr, name);
		when(window.hasEndpoint()).thenReturn(Boolean.FALSE);
		return window;
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// basics

	@Test
	public void shouldHaveSimpleDefaults() throws Exception
	{
		assertSame(key, session.getSessionKey());
		assertTrue(session.isValid());
		assertTrue(session.shouldTest());
		assertNull(session.getMessageLogger(mock(IWindow.class)));
		assertDoesNotThrow(() -> session.init(Map.of()));
		assertDoesNotThrow(() -> session.onOpen(Map.of()));
		assertDoesNotThrow(session::sessionExpired);
		assertDoesNotThrow(() -> session.handleMessage(new JSONObject("{\"unknown\":true}")));
	}

	@Test
	public void shouldKeepHttpSession()
	{
		HttpSession httpSession = mock(HttpSession.class);
		assertNull(session.getHttpSession());

		session.setHttpSession(httpSession);

		assertSame(httpSession, session.getHttpSession());
	}

	@Test
	public void shouldRegisterFormAndConsoleLoggerServerServicesByDefault()
	{
		assertSame(FormServiceHandler.INSTANCE, session.getServerService("formService"));
		assertInstanceOf(ConsoleLoggerServiceHandler.class, session.getServerService("consoleLogger"));
		assertNull(session.getServerService("unknown"));
	}

	@Test
	public void shouldRegisterServerServicesAndIgnoreNull()
	{
		IServerService custom = mock(IServerService.class);

		session.registerServerService("custom", custom);
		session.registerServerService("nothing", null);

		assertSame(custom, session.getServerService("custom"));
		assertNull(session.getServerService("nothing"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// windows

	@Test
	public void shouldCreateNumberedWindowsWhenNoNumberIsGiven()
	{
		IWindow first = session.getOrCreateWindow(-1, "a");
		IWindow second = session.getOrCreateWindow(-1, "a");

		assertNotSame(first, second);
		assertEquals(1, first.getNr());
		assertEquals(2, second.getNr());
		assertEquals(List.of(first, second), session.createdWindows);
	}

	@Test
	public void shouldFindExistingWindowByNumberAndName()
	{
		IWindow named = session.getOrCreateWindow(-1, "a");
		IWindow unnamed = session.getOrCreateWindow(-1, null);

		assertSame(named, session.getOrCreateWindow(1, "a"));
		assertSame(unnamed, session.getOrCreateWindow(2, null));
		assertEquals(2, session.createdWindows.size());
	}

	@Test
	public void shouldCreateNewWindowWhenNumberExistsWithOtherName()
	{
		// happens when a new browser tab is opened with a copy of the session storage (that contains the window number) of another tab
		IWindow named = session.getOrCreateWindow(-1, "a");

		IWindow otherName = session.getOrCreateWindow(1, "b");
		IWindow noName = session.getOrCreateWindow(1, null);

		assertNotSame(named, otherName);
		assertNotSame(named, noName);
		assertEquals(3, session.createdWindows.size());
		assertEquals(2, otherName.getNr());
		assertEquals(3, noName.getNr());
	}

	@Test
	public void shouldCreateRealWindowByDefault()
	{
		session.useRealWindows = true;

		IWindow window = session.getOrCreateWindow(-1, "real");

		assertInstanceOf(BaseWindow.class, window);
		assertEquals(1, window.getNr());
		assertEquals("real", window.getName());
		assertSame(session, window.getSession());
	}

	@Test
	public void shouldOnlyReturnWindowsThatHaveAnEndpoint()
	{
		IWindow connected = session.getOrCreateWindow(-1, "a");
		IWindow disconnected = windowWithoutEndpoint(-1, "b");

		assertEquals(List.of(connected), List.copyOf(session.getWindows()));
		assertEquals(2, session.createdWindows.size());
		assertNotSame(connected, disconnected);
	}

	@Test
	public void shouldFindActiveWindowByName()
	{
		IWindow named = session.getOrCreateWindow(-1, "a");
		windowWithoutEndpoint(-1, "b");
		IWindow unnamed = session.getOrCreateWindow(-1, null);

		assertSame(named, session.getActiveWindow("a"));
		assertSame(unnamed, session.getActiveWindow(null));
		assertNull(session.getActiveWindow("b")); // exists, but has no endpoint
		assertNull(session.getActiveWindow("unknown"));
	}

	@Test
	public void shouldRunActionForWindowsWithEndpointOnly()
	{
		IWindow connected = session.getOrCreateWindow(-1, "a");
		windowWithoutEndpoint(-1, "b");
		List<IWindow> seen = new ArrayList<>();

		session.forAllWindows(seen::add);

		assertEquals(List.of(connected), seen);
	}

	@Test
	public void shouldReturnLatestPingTimeOfWindows()
	{
		assertEquals(0, session.getLastPingTime());
		IWindow first = session.getOrCreateWindow(-1, "a");
		IWindow second = session.getOrCreateWindow(-1, "b");
		when(first.getLastPingTime()).thenReturn(100L);
		when(second.getLastPingTime()).thenReturn(300L);

		assertEquals(300L, session.getLastPingTime());
	}

	@Test
	public void shouldTrackLastAccessOfWindows()
	{
		assertEquals(Long.MIN_VALUE, session.getLastAccessed()); // no windows
		long before = System.currentTimeMillis();
		IWindow window = session.getOrCreateWindow(-1, "a");

		session.updateLastAccessed(window);
		session.updateLastAccessed(mock(IWindow.class)); // unknown windows are ignored

		assertTrue(session.getLastAccessed() >= before);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// window timeout

	@Test
	public void shouldUseSessionSpecificWindowTimeoutWhenSet()
	{
		assertEquals(Long.parseLong(BaseWebsocketSession.DEFAULT_WINDOW_TIMEOUT), session.getWindowTimeout());

		session.setSessionWindowTimeout(Long.valueOf(15));

		assertEquals(15, session.getWindowTimeout());
	}

	@Test
	public void shouldReportNoWindowsLeftWhenThereWereNone()
	{
		assertTrue(session.checkForWindowActivity());
	}

	@Test
	public void shouldKeepWindowsThatPingedRecently()
	{
		IWindow window = session.getOrCreateWindow(-1, "a");
		when(window.getLastPingTime()).thenReturn(System.currentTimeMillis());

		assertFalse(session.checkForWindowActivity());

		verify(window, never()).dispose();
		assertEquals(List.of(window), List.copyOf(session.getWindows()));
	}

	@Test
	public void shouldFallBackToLastAccessWhenWindowNeverPinged()
	{
		IWindow window = session.getOrCreateWindow(-1, "a"); // getLastPingTime() is 0, so the time of creation counts

		assertFalse(session.checkForWindowActivity());
		verify(window, never()).dispose();

		session.setSessionWindowTimeout(Long.valueOf(-1)); // everything counts as timed out

		assertTrue(session.checkForWindowActivity());
		verify(window).dispose();
	}

	@Test
	public void shouldDisposeAndRemoveOnlyTheWindowsThatTimedOut()
	{
		IWindow stale = session.getOrCreateWindow(-1, "stale");
		IWindow fresh = session.getOrCreateWindow(-1, "fresh");
		when(stale.getLastPingTime()).thenReturn(1L); // a long time ago
		when(fresh.getLastPingTime()).thenReturn(System.currentTimeMillis());

		assertFalse(session.checkForWindowActivity()); // 1 window is left

		verify(stale).dispose();
		verify(fresh, never()).dispose();
		assertEquals(List.of(fresh), List.copyOf(session.getWindows()));
	}

	@Test
	public void shouldRemoveTimedOutWindowsEvenWhenDisposeFails()
	{
		IWindow failing = session.getOrCreateWindow(-1, "a");
		IWindow other = session.getOrCreateWindow(-1, "b");
		when(failing.getLastPingTime()).thenReturn(1L);
		when(other.getLastPingTime()).thenReturn(1L);
		doThrow(new IllegalStateException("expected by the test")).when(failing).dispose();

		assertTrue(session.checkForWindowActivity());

		verify(failing).dispose();
		verify(other).dispose();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// event dispatcher

	@Test
	public void shouldNotCreateDispatcherWhenNotAsked()
	{
		assertNull(session.getEventDispatcher(false));
	}

	@Test
	public void shouldCreateAndStartDispatcherThreadOnce() throws Exception
	{
		AtomicReference<String> threadName = new AtomicReference<>();
		AtomicBoolean daemon = new AtomicBoolean();
		CountDownLatch started = new CountDownLatch(1);
		IEventDispatcher dispatcher = mock(IEventDispatcher.class);
		doAnswer(invocation -> {
			threadName.set(Thread.currentThread().getName());
			daemon.set(Thread.currentThread().isDaemon());
			started.countDown();
			return null;
		}).when(dispatcher).run();
		session.dispatcherToCreate = dispatcher;

		IEventDispatcher first = session.getEventDispatcher();
		IEventDispatcher second = session.getEventDispatcher(true);

		assertSame(dispatcher, first);
		assertSame(dispatcher, second);
		assertSame(dispatcher, session.getEventDispatcher(false));
		assertTrue(started.await(10, TimeUnit.SECONDS));
		assertEquals("Executor,uuid:" + key, threadName.get());
		assertTrue(daemon.get());
		verify(dispatcher, times(1)).run();
	}

	@Test
	public void shouldFallBackToEmptyDispatcherWhenNoneCanBeCreated()
	{
		session.dispatcherToCreate = null; // like a client that was already shut down

		assertSame(IEventDispatcher.EMPTY, session.getEventDispatcher());
	}

	@Test
	public void shouldCreateRealEventDispatcherByDefaultAndStopItOnDispose()
	{
		session.useRealDispatcher = true;

		IEventDispatcher dispatcher = session.getEventDispatcher();

		assertInstanceOf(EventDispatcher.class, dispatcher);
		session.dispose(); // destroys the dispatcher thread
		assertSame(IEventDispatcher.EMPTY, session.getEventDispatcher(false));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// dispose

	@Test
	public void shouldCallDisposeHandlersOnceAndOnlyOnceEach()
	{
		Disposehandler handler = mock(Disposehandler.class);
		Disposehandler failing = mock(Disposehandler.class);
		doThrow(new IllegalStateException("expected by the test")).when(failing).disposed();
		session.addDisposehandler(failing);
		session.addDisposehandler(handler);
		session.addDisposehandler(handler); // adding the same handler twice does not call it twice

		session.dispose();
		session.dispose(); // the handlers were cleared by the first dispose

		verify(handler, times(1)).disposed();
		verify(failing, times(1)).disposed(); // a failing handler does not stop the others
		assertEquals(2, session.onDisposeCalls);
	}

	@Test
	public void shouldNotCallRemovedDisposeHandler()
	{
		Disposehandler removed = mock(Disposehandler.class);
		Disposehandler kept = mock(Disposehandler.class);
		session.addDisposehandler(removed);
		session.addDisposehandler(kept);

		session.removeDisposehandler(removed);
		session.removeDisposehandler(mock(Disposehandler.class)); // unknown handlers are ignored
		session.dispose();

		verify(removed, never()).disposed();
		verify(kept, times(1)).disposed();
	}

	@Test
	public void shouldCloseWindowsWithEndpointAndForgetAllWindowsOnDispose()
	{
		IWindow connected = session.getOrCreateWindow(-1, "a");
		IWindow failing = session.getOrCreateWindow(-1, "b");
		IWindow disconnected = windowWithoutEndpoint(-1, "c");
		doThrow(new IllegalStateException("expected by the test")).when(failing).closeSession();

		session.dispose();

		verify(connected).closeSession();
		verify(failing).closeSession();
		verify(disconnected, never()).closeSession();
		assertTrue(session.getWindows().isEmpty());
		assertEquals(Long.MIN_VALUE, session.getLastAccessed()); // no window references left
	}

	@Test
	public void shouldDestroyDispatcherOnDisposeAndNotCreateANewOneAfterwards()
	{
		IEventDispatcher dispatcher = mock(IEventDispatcher.class);
		session.dispatcherToCreate = dispatcher;
		session.getEventDispatcher();

		session.dispose();

		verify(dispatcher).destroy();
		assertSame(IEventDispatcher.EMPTY, session.getEventDispatcher()); // a running event could still ask for it
	}

	@Test
	public void shouldForgetClientServicesOnDispose()
	{
		session.getClientService("some-service");
		assertEquals(1, session.getServices().size());

		session.dispose();

		assertTrue(session.getServices().isEmpty());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// client services

	@Test
	public void shouldCreateClientServiceOnlyOnce()
	{
		IClientService first = session.getClientService("some-service");
		IClientService second = session.getClientService("some-service");

		assertSame(first, second);
		assertEquals(1, session.createdClientServices.size());
		assertEquals(List.of(first), List.copyOf(session.getServices()));
	}

	@Test
	public void shouldNotAllowModificationOfServicesCollection()
	{
		session.getClientService("some-service");

		assertThrows(UnsupportedOperationException.class, () -> session.getServices().clear());
	}

	@Test
	public void shouldFindServiceByScriptingNameAfterItWasCreated()
	{
		IClientService service = session.getClientService("some-service"); // scripting name is 'someservice'

		assertSame(service, session.getClientServiceByScriptingName("someservice"));
	}

	@Test
	public void shouldUseRegisteredClientServiceInsteadOfCreatingOne()
	{
		IClientService registered = mock(IClientService.class);
		when(registered.getName()).thenReturn("reg-service");
		when(registered.getScriptingName()).thenReturn("regservice");

		session.registerClientService(registered);
		session.registerClientService(null); // ignored

		assertSame(registered, session.getClientService("reg-service"));
		assertSame(registered, session.getClientServiceByScriptingName("regservice"));
		assertTrue(session.createdClientServices.isEmpty());
	}

	@Test
	public void shouldCreateSabloAndTypesRegistryServicesOnceFromClientServices()
	{
		SabloService sablo = session.getSabloService();
		TypesRegistryService typesRegistry = session.getTypesRegistryService();

		assertSame(sablo, session.getSabloService());
		assertSame(typesRegistry, session.getTypesRegistryService());
		assertTrue(session.createdClientServices.containsKey(SabloService.SABLO_SERVICE));
		assertTrue(session.createdClientServices.containsKey(TypesRegistryService.TYPES_REGISTRY_SERVICE));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// pushing changes

	@Test
	public void shouldPushChangesToWindowsWhenValueChanges() throws Exception
	{
		IWindow window = session.getOrCreateWindow(-1, "a");
		IWindow other = session.getOrCreateWindow(-1, "b");
		CurrentWindow.set(window);

		session.valueChanged();

		verify(window).sendChanges();
		verify(other).sendChanges(); // changes go to all windows of the session
	}

	@Test
	public void shouldNotPushChangesWithoutCurrentWindow() throws Exception
	{
		IWindow window = session.getOrCreateWindow(-1, "a");

		session.valueChanged();

		verify(window, never()).sendChanges();
	}

	@Test
	public void shouldNotPushChangesWhenCurrentWindowHasNoEndpoint() throws Exception
	{
		IWindow window = session.getOrCreateWindow(-1, "a");
		CurrentWindow.set(window);
		when(window.hasEndpoint()).thenReturn(Boolean.FALSE);

		session.valueChanged();

		verify(window, never()).sendChanges();
	}

	@Test
	public void shouldPostponePushingWhileAnEventIsBeingHandled() throws Exception
	{
		IWindow window = session.getOrCreateWindow(-1, "a");
		CurrentWindow.set(window);

		session.startHandlingEvent();
		session.startHandlingEvent();
		session.valueChanged();
		session.stopHandlingEvent(); // 1 event is still running
		verify(window, never()).sendChanges();

		session.stopHandlingEvent(); // done: the changes are pushed

		verify(window, times(1)).sendChanges();
	}

	@Test
	public void shouldNotPushRecursivelyWhileAlreadyPushing() throws Exception
	{
		IWindow window = session.getOrCreateWindow(-1, "a");
		CurrentWindow.set(window);
		doAnswer(invocation -> {
			session.valueChanged(); // for example a toJSON that marks something as changed again
			return null;
		}).when(window).sendChanges();

		session.valueChanged();

		verify(window, times(1)).sendChanges();
	}

	@Test
	public void shouldKeepPushingAfterAFailedPush() throws Exception
	{
		IWindow window = session.getOrCreateWindow(-1, "a");
		CurrentWindow.set(window);
		doThrow(new IOException("expected by the test")).doNothing().when(window).sendChanges();

		session.valueChanged(); // fails, only logged
		session.valueChanged();

		verify(window, times(2)).sendChanges();
	}
}
