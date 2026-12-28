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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.sablo.IllegalChangeFromClientException;
import org.sablo.eventthread.EventDispatcher;
import org.sablo.eventthread.IEventDispatcher;

import jakarta.servlet.http.HttpSession;
import jakarta.websocket.CloseReason;
import jakarta.websocket.CloseReason.CloseCodes;
import jakarta.websocket.RemoteEndpoint;
import jakarta.websocket.Session;

/**
 * Unit tests for {@link WebsocketEndpoint}: starting (finding or creating the websocket session and window), closing, the handling of every kind of message
 * that comes in from the browser, sending, and waiting for the response of a sync call.<br/>
 * The browser is a mocked jakarta {@link Session}; the websocket session, its window and its event dispatcher are mocks as well. The websocket session is
 * created through a factory registered in the {@link WebsocketSessionManager} (that is static, so every test uses an own endpoint type and http session
 * and removes what it created again in {@link #tearDown()}).<br/>
 * By default the mocked event dispatcher runs added events right away, on the calling thread; {@link #captureEvents()} makes it queue them instead so a test
 * can run them later.
 */
@SuppressWarnings("nls")
@Timeout(60)
public class WebsocketEndpointTest
{
	private static final AtomicInteger UNIQUE = new AtomicInteger();

	private static final String SERVICE_CALL = "{\"service\":\"svc\",\"methodname\":\"m\",\"args\":{\"a\":1},\"cmsgid\":9}";

	private final List<WebsocketSessionKey> keysToRemove = new CopyOnWriteArrayList<>();
	private final List<Runnable> queuedEvents = new ArrayList<>();
	private final Map<String, List<String>> requestParams = new HashMap<>();

	private final Session wsMock = mock(Session.class);
	private final RemoteEndpoint.Basic remote = mock(RemoteEndpoint.Basic.class);
	private final IWebsocketSession wsSession = mock(IWebsocketSession.class);
	private final IWindow window = mock(IWindow.class);
	private final IEventDispatcher dispatcher = mock(IEventDispatcher.class);
	private final IMessageLogger messageLogger = mock(IMessageLogger.class);
	private final IServerService serverService = mock(IServerService.class);

	private String endpointType;
	private HttpSession http;
	private IWebsocketSessionFactory factory;
	private IWindow windowLeftBehindByOtherTests;

	@BeforeEach
	public void setUp() throws Exception
	{
		windowLeftBehindByOtherTests = CurrentWindow.set(null);
		endpointType = "endpoint-test-type-" + UNIQUE.incrementAndGet();
		http = httpSession("endpoint-http-" + UNIQUE.incrementAndGet());

		when(wsMock.getRequestParameterMap()).thenReturn(requestParams);
		when(wsMock.isOpen()).thenReturn(Boolean.TRUE);
		when(wsMock.getBasicRemote()).thenReturn(remote);

		when(wsSession.isValid()).thenReturn(Boolean.TRUE);
		when(wsSession.getEventDispatcher()).thenReturn(dispatcher);
		when(wsSession.getOrCreateWindow(anyInt(), any())).thenReturn(window);
		when(wsSession.getMessageLogger(window)).thenReturn(messageLogger);
		when(wsSession.getHttpSession()).thenReturn(http);
		when(wsSession.getLogInformation()).thenReturn("log-info");
		when(wsSession.getServerService("svc")).thenReturn(serverService);
		when(window.getSession()).thenReturn(wsSession);

		runEventsImmediately();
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

	/** The endpoint under test, with the http session lookup (the only abstract method) steered by the test. */
	private static class TestEndpoint extends WebsocketEndpoint
	{
		HttpSession httpSessionToReturn;
		RuntimeException failureToGetHttpSession;
		int onStartCalls;
		final List<Exception> handledExceptions = new ArrayList<>();

		TestEndpoint(String endpointType)
		{
			super(endpointType);
		}

		@Override
		protected HttpSession getHttpSession(Session session)
		{
			if (failureToGetHttpSession != null) throw failureToGetHttpSession;
			return httpSessionToReturn;
		}

		@Override
		protected void onStart()
		{
			onStartCalls++;
		}

		@Override
		protected void handleException(Exception e, IWebsocketSession session)
		{
			handledExceptions.add(e);
		}
	}

	/** An http session whose attributes really are stored (the session manager keeps its counters in there). */
	private static HttpSession httpSession(String id)
	{
		Map<String, Object> attributes = new ConcurrentHashMap<>();
		HttpSession httpSession = mock(HttpSession.class);
		when(httpSession.getId()).thenReturn(id);
		when(httpSession.getAttribute(anyString())).thenAnswer(invocation -> attributes.get(invocation.<String> getArgument(0)));
		doAnswer(invocation -> {
			attributes.put(invocation.getArgument(0), invocation.getArgument(1));
			return null;
		}).when(httpSession).setAttribute(anyString(), any());
		return httpSession;
	}

	private void runEventsImmediately()
	{
		doAnswer(invocation -> {
			invocation.<Runnable> getArgument(0).run();
			return null;
		}).when(dispatcher).addEvent(any(Runnable.class));
		doAnswer(invocation -> {
			invocation.<Runnable> getArgument(0).run();
			return null;
		}).when(dispatcher).addEvent(any(Runnable.class), anyInt());
	}

	private void captureEvents()
	{
		queuedEvents.clear();
		doAnswer(invocation -> {
			queuedEvents.add(invocation.getArgument(0));
			return null;
		}).when(dispatcher).addEvent(any(Runnable.class));
		doAnswer(invocation -> {
			queuedEvents.add(invocation.getArgument(0));
			return null;
		}).when(dispatcher).addEvent(any(Runnable.class), anyInt());
	}

	private void registerFactory() throws Exception
	{
		factory = mock(IWebsocketSessionFactory.class);
		when(factory.createSession(any())).thenAnswer(invocation -> {
			WebsocketSessionKey key = invocation.getArgument(0);
			doReturn(key).when(wsSession).getSessionKey();
			keysToRemove.add(key);
			return wsSession;
		});
		WebsocketSessionManager.setWebsocketSessionFactory(endpointType, factory);
	}

	private TestEndpoint newEndpoint()
	{
		TestEndpoint endpoint = new TestEndpoint(endpointType);
		endpoint.httpSessionToReturn = http;
		return endpoint;
	}

	private TestEndpoint startedEndpoint() throws Exception
	{
		registerFactory();
		TestEndpoint endpoint = newEndpoint();
		endpoint.start(wsMock, "5", "myWindow", "3");
		return endpoint;
	}

	private CloseReason sessionWasClosedWith() throws IOException
	{
		ArgumentCaptor<CloseReason> captor = ArgumentCaptor.forClass(CloseReason.class);
		verify(wsMock).close(captor.capture());
		return captor.getValue();
	}

	private ClientToServerCallReturnValue returnValueSentToClient()
	{
		ArgumentCaptor<ClientToServerCallReturnValue> captor = ArgumentCaptor.forClass(ClientToServerCallReturnValue.class);
		verify(window).setClientToServerCallReturnValueForChanges(captor.capture());
		return captor.getValue();
	}

	private IWebsocketSession probeSessionInManager()
	{
		IWebsocketSession probe = mock(IWebsocketSession.class);
		WebsocketSessionKey key = new WebsocketSessionKey("endpoint-probe-" + UNIQUE.incrementAndGet(), 1);
		doReturn(key).when(probe).getSessionKey();
		keysToRemove.add(key);
		WebsocketSessionManager.addSession(probe);
		return probe;
	}

	/** Makes a sync call that is waiting for a response get the given response text from the browser. */
	private void browserAnswersSuspendWith(TestEndpoint endpoint, String responseJson) throws Exception
	{
		doAnswer(invocation -> {
			endpoint.incoming(responseJson, true);
			return null;
		}).when(dispatcher).suspend(any(), anyInt(), anyLong());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// start: cases where the browser is sent away

	@Test
	public void shouldCancelSessionWhenHttpSessionCannotBeFound() throws Exception
	{
		registerFactory();
		TestEndpoint endpoint = newEndpoint();
		endpoint.httpSessionToReturn = null; // for example after a server restart

		endpoint.start(wsMock, "5", "myWindow", "3");

		CloseReason reason = sessionWasClosedWith();
		assertEquals(CloseCodes.CANNOT_ACCEPT, reason.getCloseCode());
		assertEquals(IWebsocketEndpoint.CLOSE_REASON_CLIENT_OUT_OF_SYNC, reason.getReasonPhrase());
		assertFalse(endpoint.hasSession());
		verify(factory, never()).createSession(any());
	}

	@Test
	public void shouldCancelSessionWhenClientNumberCannotBeParsed() throws Exception
	{
		registerFactory();
		TestEndpoint endpoint = newEndpoint();

		endpoint.start(wsMock, "not-a-number", "myWindow", "3");

		assertEquals(IWebsocketEndpoint.CLOSE_REASON_CLIENT_OUT_OF_SYNC, sessionWasClosedWith().getReasonPhrase());
		verify(factory, never()).createSession(any());
	}

	@Test
	public void shouldCancelSessionWhenLookingUpTheHttpSessionFails() throws Exception
	{
		registerFactory();
		TestEndpoint endpoint = newEndpoint();
		endpoint.failureToGetHttpSession = new IllegalArgumentException("connectNr session parameter missing");

		endpoint.start(wsMock, "5", "myWindow", "3");

		assertEquals(CloseCodes.CANNOT_ACCEPT, sessionWasClosedWith().getCloseCode());
		verify(factory, never()).createSession(any());
	}

	@Test
	public void shouldCancelSessionWhenBrowserReconnectsToASessionThatIsGone() throws Exception
	{
		registerFactory();
		requestParams.put("lastServerMessageNumber", List.of("12")); // the browser thinks it can continue an existing session
		TestEndpoint endpoint = newEndpoint();

		endpoint.start(wsMock, "5", "myWindow", "3");

		assertEquals(IWebsocketEndpoint.CLOSE_REASON_CLIENT_OUT_OF_SYNC, sessionWasClosedWith().getReasonPhrase());
		verify(factory, never()).createSession(any()); // a reconnect never creates a new session
	}

	@Test
	public void shouldCloseSessionWhenNoWebsocketSessionCanBeCreated() throws Exception
	{
		TestEndpoint endpoint = newEndpoint(); // no session factory registered for this endpoint type

		endpoint.start(wsMock, "5", "myWindow", "3");

		CloseReason reason = sessionWasClosedWith();
		assertEquals(CloseCodes.GOING_AWAY, reason.getCloseCode());
		assertEquals("CLIENT-SHUTDOWN", reason.getReasonPhrase());
		assertNull(endpoint.getWindow());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// start: normal cases

	@Test
	public void shouldBindWindowAndSendInitialSetup() throws Exception
	{
		registerFactory();
		TestEndpoint endpoint = newEndpoint();

		endpoint.start(wsMock, "5", "myWindow", "3");

		verify(wsSession).getOrCreateWindow(3, "myWindow");
		verify(wsSession).init(requestParams);
		verify(window).setEndpoint(endpoint);
		verify(messageLogger).endPointStarted(wsMock);
		verify(window).onOpen(requestParams);
		verify(wsSession).onOpen(requestParams);
		assertEquals(1, endpoint.onStartCalls);
		assertSame(window, endpoint.getWindow());
		assertSame(messageLogger, endpoint.messageLogger);
		assertSame(wsMock, endpoint.getSession());
		assertTrue(endpoint.hasSession());
		assertFalse(CurrentWindow.exists()); // the current window is only set while starting
	}

	@Test
	public void shouldTreatTextNullAsNoClientNumberWindowNumberOrWindowName() throws Exception
	{
		registerFactory();
		TestEndpoint endpoint = newEndpoint();

		endpoint.start(wsMock, "null", "null", "NULL");

		verify(wsSession).getOrCreateWindow(-1, null);
		assertSame(window, endpoint.getWindow());
	}

	@Test
	public void shouldNotOpenWindowWhenSessionWasClosedBeforeTheInitialSetupRuns() throws Exception
	{
		captureEvents();
		TestEndpoint endpoint = startedEndpoint();
		assertEquals(1, queuedEvents.size()); // the setup is sent from the event thread, not from the thread of the connection

		endpoint.closeSession();
		CurrentWindow.runForWindow(window, queuedEvents.get(0));

		verify(window).setEndpoint(endpoint);
		verify(window, never()).onOpen(any());
		verify(wsSession, never()).onOpen(any());
		assertEquals(0, endpoint.onStartCalls);
	}

	@Test
	public void shouldNotOpenWindowWhenInitialSetupRunsForAnotherCurrentWindow() throws Exception
	{
		captureEvents();
		TestEndpoint endpoint = startedEndpoint();

		queuedEvents.get(0).run(); // no current window set here

		verify(window, never()).onOpen(any());
		assertEquals(0, endpoint.onStartCalls);
	}

	@Test
	public void shouldNotOpenWebsocketSessionWhenBrowserSessionIsNotOpenAnymore() throws Exception
	{
		when(wsMock.isOpen()).thenReturn(Boolean.FALSE);

		TestEndpoint endpoint = startedEndpoint();

		verify(window).onOpen(requestParams);
		assertEquals(1, endpoint.onStartCalls);
		verify(wsSession, never()).onOpen(any());
		assertFalse(endpoint.hasSession());
	}

	@Test
	public void shouldReportAndRethrowFailureOfSessionInit() throws Exception
	{
		registerFactory();
		IllegalStateException failure = new IllegalStateException("expected by the test");
		doThrow(failure).when(wsSession).init(any());
		TestEndpoint endpoint = newEndpoint();

		IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> endpoint.start(wsMock, "5", "myWindow", "3"));

		assertSame(failure, thrown);
		assertEquals(List.of(failure), endpoint.handledExceptions);
		assertFalse(CurrentWindow.exists());
	}

	@Test
	public void shouldReuseExistingSessionWhenBrowserReconnects() throws Exception
	{
		TestEndpoint first = startedEndpoint();
		requestParams.put("lastServerMessageNumber", List.of("1"));
		TestEndpoint second = newEndpoint();

		second.start(wsMock, "5", "myWindow", "3");

		verify(factory, times(1)).createSession(any());
		verify(window).setEndpoint(second);
		assertSame(window, second.getWindow());
		assertNotNull(first.getWindow());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// closing

	@Test
	public void shouldCloseBrowserSessionAndUnbindWindow() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.closeSession();

		CloseReason reason = sessionWasClosedWith();
		assertEquals(CloseCodes.GOING_AWAY, reason.getCloseCode());
		assertEquals("CLIENT-SHUTDOWN", reason.getReasonPhrase());
		verify(window).setEndpoint(null);
		verify(messageLogger).endPointClosed();
		assertFalse(endpoint.hasSession());
		assertNull(endpoint.getSession());
		assertNull(endpoint.getWindow());
	}

	@Test
	public void shouldIgnoreFailureWhenClosingBrowserSession() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		doThrow(new IOException("expected by the test")).when(wsMock).close(any());

		assertDoesNotThrow(() -> endpoint.closeSession());

		assertNull(endpoint.getWindow());
	}

	@Test
	public void shouldCloseWithGivenReasonWhenCancelling() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.cancelSession("some reason");

		CloseReason reason = sessionWasClosedWith();
		assertEquals(CloseCodes.CANNOT_ACCEPT, reason.getCloseCode());
		assertEquals("some reason", reason.getReasonPhrase());
	}

	@Test
	public void shouldAllowClosingAnEndpointThatWasNeverStarted()
	{
		TestEndpoint endpoint = newEndpoint();

		assertDoesNotThrow(() -> endpoint.closeSession());
		assertDoesNotThrow(() -> endpoint.cancelSession("x"));
		assertFalse(endpoint.hasSession());
	}

	@Test
	public void shouldCancelPendingSyncCallsAndUnbindWindowOnCloseByBrowser() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		RuntimeException noResponse = assertThrows(RuntimeException.class, () -> endpoint.waitResponse(Integer.valueOf(11), true));
		assertTrue(noResponse.getMessage().startsWith("Unexpected")); // the dispatcher mock never delivers a response, so message 11 stays pending

		endpoint.onClose(new CloseReason(CloseCodes.GOING_AWAY, "browser refresh"));

		verify(dispatcher).addEvent(any(Runnable.class), eq(IEventDispatcher.EVENT_LEVEL_SYNC_API_CALL));
		verify(dispatcher).cancelSuspend(eq(Integer.valueOf(11)), contains("GOING_AWAY"));
		verify(window).setEndpoint(null);
		assertNull(endpoint.getWindow());
		assertFalse(endpoint.hasSession());
	}

	@Test
	public void shouldNotCancelAnythingOnSecondCloseWhenNothingIsPendingAnymore() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		endpoint.onClose(new CloseReason(CloseCodes.GOING_AWAY, "first"));

		assertDoesNotThrow(() -> endpoint.onClose(new CloseReason(CloseCodes.GOING_AWAY, "second")));

		verify(dispatcher, never()).cancelSuspend(any(), anyString());
		verify(window, times(1)).setEndpoint(null);
	}

	@Test
	public void shouldUnbindWindowDirectlyOnCloseWhenThereIsNoEventDispatcher() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(wsSession.getEventDispatcher()).thenReturn(null);

		endpoint.onClose(new CloseReason(CloseCodes.NORMAL_CLOSURE, "done"));

		verify(window).setEndpoint(null);
		assertNull(endpoint.getWindow());
	}

	@Test
	public void shouldUnbindWindowDirectlyOnCloseWhenWindowHasNoSession() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(window.getSession()).thenReturn(null);

		endpoint.onClose(new CloseReason(CloseCodes.NORMAL_CLOSURE, "done"));

		verify(window).setEndpoint(null);
	}

	@Test
	public void shouldHandleCloseOfEndpointThatWasNeverStarted()
	{
		TestEndpoint endpoint = newEndpoint();

		assertDoesNotThrow(() -> endpoint.onClose(new CloseReason(CloseCodes.NORMAL_CLOSURE, "done")));
	}

	@Test
	public void shouldCloseInactiveSessionsOnCloseExceptForServiceRestart() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		IWebsocketSession probe = probeSessionInManager();

		endpoint.onClose(new CloseReason(CloseCodes.SERVICE_RESTART, "restart"));
		verify(probe, never()).checkForWindowActivity(); // the sessions of a restarting server are not touched

		endpoint.onClose(new CloseReason(CloseCodes.GOING_AWAY, "refresh"));
		verify(probe).checkForWindowActivity();
	}

	@Test
	public void shouldOnlyLogErrors()
	{
		TestEndpoint endpoint = newEndpoint();

		assertDoesNotThrow(() -> endpoint.onError(new IOException("connection reset")));
		assertDoesNotThrow(() -> endpoint.onError(new IllegalStateException("expected by the test")));
	}

	@Test
	public void shouldKnowItsTypeAndReportSessionOpenState()
	{
		TestEndpoint endpoint = newEndpoint();

		assertEquals(endpointType, endpoint.getEndpointType());
		assertFalse(endpoint.hasSession());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// incoming: heartbeat and bookkeeping

	@Test
	public void shouldAnswerPingWithPong() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("P", true);

		verify(remote).sendText("p");
		verify(serverService, never()).executeMethod(any(), any());
	}

	@Test
	public void shouldSurviveFailureToAnswerPing() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		doThrow(new IOException("expected by the test")).when(remote).sendText("p");

		assertDoesNotThrow(() -> endpoint.incoming("P", true));
	}

	@Test
	public void shouldIgnorePong() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("p", true);

		verify(remote, never()).sendText(anyString());
		verify(messageLogger, never()).messageReceived(anyString());
	}

	@Test
	public void shouldUpdateLastPingTimeForEveryCompleteMessage() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		long start = System.currentTimeMillis();
		while (System.currentTimeMillis() == start)
		{
			// the clock only has millisecond resolution; wait until it moved so that a real update can be told from the initial value
		}
		long afterStart = System.currentTimeMillis();

		endpoint.incoming("{\"partial\":", false); // not complete: no update
		assertTrue(endpoint.getLastPingTime() < afterStart);

		endpoint.incoming("true}", true);

		assertTrue(endpoint.getLastPingTime() >= afterStart);
	}

	@Test
	public void shouldIgnoreMessagesWhenWindowIsAlreadyUnbound() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		endpoint.closeSession();

		endpoint.incoming(SERVICE_CALL, true);

		verify(serverService, never()).executeMethod(any(), any());
		verify(messageLogger, never()).messageReceived(anyString());
	}

	@Test
	public void shouldAssemblePartialMessages() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(serverService.executeMethod(eq("m"), any())).thenReturn("result");

		endpoint.incoming(SERVICE_CALL.substring(0, 10), false);
		endpoint.incoming(SERVICE_CALL.substring(10, 25), false);
		verify(serverService, never()).executeMethod(any(), any());
		endpoint.incoming(SERVICE_CALL.substring(25), true);

		verify(serverService).executeMethod(eq("m"), argThat((JSONObject args) -> args.optInt("a") == 1));
		verify(messageLogger).messageReceived(SERVICE_CALL);
	}

	@Test
	public void shouldNotFailOnMessageThatIsNoJSON() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		IWindow previous = mock(IWindow.class);
		when(previous.getSession()).thenReturn(wsSession);
		CurrentWindow.set(previous);

		assertDoesNotThrow(() -> endpoint.incoming("this is not json", true));

		assertSame(previous, CurrentWindow.safeGet()); // the window that was current before is back
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// incoming: responses to sync calls

	@Test
	public void shouldResumeSuspendedCallForResponseOfBrowser() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("{\"smsgid\":3,\"ret\":\"x\"}", true);

		verify(dispatcher).addEvent(any(Runnable.class), eq(IEventDispatcher.EVENT_LEVEL_SYNC_API_CALL));
		verify(dispatcher).resume(Integer.valueOf(3));
	}

	@Test
	public void shouldSetCurrentWindowWhileHandlingMessage() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		AtomicReference<IWindow> seen = new AtomicReference<>();
		when(serverService.executeMethod(eq("m"), any())).thenAnswer(invocation -> {
			seen.set(CurrentWindow.safeGet());
			return null;
		});

		endpoint.incoming(SERVICE_CALL, true);

		assertSame(window, seen.get());
		assertFalse(CurrentWindow.exists());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// incoming: calls to server services

	@Test
	public void shouldExecuteServiceMethodAndSendReturnValueWithChanges() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(serverService.executeMethod(eq("m"), any())).thenReturn("result");

		endpoint.incoming(SERVICE_CALL, true);

		ClientToServerCallReturnValue ret = returnValueSentToClient();
		assertEquals("result", ret.retValOrErrorMessage);
		assertTrue(ret.success);
		assertEquals(Integer.valueOf(9), ret.cmsgid);
		verify(window).sendChanges();
		verify(dispatcher).addEvent(any(Runnable.class), eq(IEventDispatcher.EVENT_LEVEL_DEFAULT));
	}

	@Test
	public void shouldNotSendReturnValueWhenBrowserDoesNotWantOne() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("{\"service\":\"svc\",\"methodname\":\"m\",\"args\":{}}", true);

		verify(serverService).executeMethod(eq("m"), any());
		verify(window, never()).setClientToServerCallReturnValueForChanges(any());
		verify(window, never()).sendChanges();
	}

	@Test
	public void shouldSendErrorWhenServiceMethodFails() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(serverService.executeMethod(eq("m"), any())).thenThrow(new Exception("boom"));

		endpoint.incoming(SERVICE_CALL, true);

		ClientToServerCallReturnValue ret = returnValueSentToClient();
		// the exception message must not reach the client (SVY-22001), only a generic text with an error id that is also in the server log
		String message = String.valueOf(ret.retValOrErrorMessage);
		assertTrue(message.matches("Error executing service call \\(error id: [0-9a-f]{8}\\)"), message);
		assertFalse(message.contains("boom"), message);
		assertFalse(ret.success);
	}

	@Test
	public void shouldAnswerWithoutValueWhenServiceMethodThrowsParseException() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(serverService.executeMethod(eq("m"), any())).thenThrow(new ParseException("expected by the test", 0));

		endpoint.incoming(SERVICE_CALL, true);

		ClientToServerCallReturnValue ret = returnValueSentToClient();
		assertNull(ret.retValOrErrorMessage);
		assertTrue(ret.success); // only logged as a warning, it is not an error for the browser
	}

	@Test
	public void shouldAnswerWithoutValueWhenServiceMethodThrowsIllegalAccess() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(serverService.executeMethod(eq("m"), any())).thenThrow(new IllegalAccessException("expected by the test"));

		endpoint.incoming(SERVICE_CALL, true);

		ClientToServerCallReturnValue ret = returnValueSentToClient();
		assertNull(ret.retValOrErrorMessage);
		assertTrue(ret.success);
	}

	@Test
	public void shouldAnswerWithoutValueWhenServiceMethodThrowsIllegalChangeFromClient() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		when(serverService.executeMethod(eq("m"), any())).thenThrow(new IllegalChangeFromClientException("blocked", "not allowed", "comp", "prop", false));

		endpoint.incoming(SERVICE_CALL, true);

		ClientToServerCallReturnValue ret = returnValueSentToClient();
		assertNull(ret.retValOrErrorMessage);
		assertTrue(ret.success);
	}

	@Test
	public void shouldSurviveFailureToSendChangesWithReturnValue() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		doThrow(new IOException("expected by the test")).when(window).sendChanges();

		assertDoesNotThrow(() -> endpoint.incoming(SERVICE_CALL, true));
	}

	@Test
	public void shouldPostponeReturnValueWhenServiceAsksForIt() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		IDelayedReturnValue delayed = mock(IDelayedReturnValue.class);
		when(delayed.getEventLevelForPostponedReturn()).thenReturn(7);
		when(delayed.getValueToReturn()).thenReturn("later");
		when(serverService.executeMethod(eq("m"), any())).thenReturn(delayed);

		endpoint.incoming(SERVICE_CALL, true);

		verify(window, never()).setClientToServerCallReturnValueForChanges(any()); // nothing was sent yet
		ArgumentCaptor<Runnable> postponed = ArgumentCaptor.forClass(Runnable.class);
		verify(dispatcher).postEvent(postponed.capture(), eq(7));

		postponed.getValue().run();

		ClientToServerCallReturnValue ret = returnValueSentToClient();
		assertEquals("later", ret.retValOrErrorMessage);
		assertTrue(ret.success);
		assertEquals(Integer.valueOf(9), ret.cmsgid);
	}

	@Test
	public void shouldNotSendReturnValueWhenEndpointWasClosedBeforeTheCallRan() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		captureEvents();
		when(serverService.executeMethod(eq("m"), any())).thenReturn("result");
		endpoint.incoming(SERVICE_CALL, true);
		assertEquals(1, queuedEvents.size());

		endpoint.closeSession();
		queuedEvents.get(0).run();

		verify(window, never()).setClientToServerCallReturnValueForChanges(any());
	}

	@Test
	public void shouldUseEventLevelOfServiceThatAsksForOne() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		IEventDispatchAwareServerService aware = mock(IEventDispatchAwareServerService.class);
		when(wsSession.getServerService("aware")).thenReturn(aware);
		when(aware.getMethodEventThreadLevel(eq("m"), any(), eq(5))).thenReturn(42);

		endpoint.incoming("{\"service\":\"aware\",\"methodname\":\"m\",\"args\":{},\"prio\":5}", true);

		verify(dispatcher).addEvent(any(Runnable.class), eq(42));
	}

	@Test
	public void shouldUseGivenPriorityAsEventLevelByDefault() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("{\"service\":\"svc\",\"methodname\":\"m\",\"args\":{},\"prio\":5}", true);

		verify(dispatcher).addEvent(any(Runnable.class), eq(5));
	}

	@Test
	public void shouldIgnoreCallToUnknownService() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("{\"service\":\"nope\",\"methodname\":\"m\",\"args\":{},\"cmsgid\":1}", true);

		verify(dispatcher, never()).addEvent(any(Runnable.class), anyInt());
		verify(window, never()).setClientToServerCallReturnValueForChanges(any());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// incoming: data pushed to client services and other messages

	@Test
	public void shouldPutPushedServiceDataOnClientService() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		IClientService clientService = mock(IClientService.class);
		when(wsSession.getClientServiceByScriptingName("svc")).thenReturn(clientService);

		endpoint.incoming("{\"servicedatapush\":\"svc\",\"changes\":{\"a\":1,\"b\":\"x\"},\"prio\":3}", true);

		verify(dispatcher).addEvent(any(Runnable.class), eq(3));
		verify(clientService).putBrowserProperty("a", Integer.valueOf(1));
		verify(clientService).putBrowserProperty("b", "x");
	}

	@Test
	public void shouldIgnoreDataPushedForUnknownClientService() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("{\"servicedatapush\":\"nope\",\"changes\":{\"a\":1}}", true);

		verify(dispatcher, never()).addEvent(any(Runnable.class), anyInt());
	}

	@Test
	public void shouldStopPushingServiceDataWhenOneOfTheChangesIsRejected() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		IClientService clientService = mock(IClientService.class);
		when(wsSession.getClientServiceByScriptingName("svc")).thenReturn(clientService);
		doThrow(new org.json.JSONException("expected by the test")).when(clientService).putBrowserProperty(anyString(), any());

		assertDoesNotThrow(() -> endpoint.incoming("{\"servicedatapush\":\"svc\",\"changes\":{\"a\":1}}", true));
	}

	@Test
	public void shouldPassOtherMessagesToTheWebsocketSession() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.incoming("{\"custom\":true}", true);

		verify(wsSession).handleMessage(argThat((JSONObject message) -> message.optBoolean("custom")));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// sending

	@Test
	public void shouldSendTextToBrowser() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.sendText("hello");

		verify(remote).sendText("hello");
	}

	@Test
	public void shouldFailToSendWithoutSession()
	{
		TestEndpoint endpoint = newEndpoint();

		assertThrows(IOException.class, () -> endpoint.sendText("hello"));
	}

	@Test
	public void shouldPrefixNumberedMessagesAndLogThem() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		endpoint.sendText(7, "{\"msg\":1}");

		verify(remote).sendText("7#{\"msg\":1}");
		verify(messageLogger).messageSend("{\"msg\":1}");
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// waiting for the response of a sync call

	@Test
	public void shouldReturnResponseOfBlockingSyncCall() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		browserAnswersSuspendWith(endpoint, "{\"smsgid\":11,\"ret\":\"hello\"}");

		Object response = endpoint.waitResponse(Integer.valueOf(11), true);

		assertEquals("hello", response);
		verify(dispatcher).suspend(eq(Integer.valueOf(11)), eq(IEventDispatcher.EVENT_LEVEL_SYNC_API_CALL), eq(EventDispatcher.CONFIGURED_TIMEOUT));
	}

	@Test
	public void shouldNotLimitWaitingForNonBlockingSyncCall() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		browserAnswersSuspendWith(endpoint, "{\"smsgid\":12,\"ret\":\"hello\"}");

		assertEquals("hello", endpoint.waitResponse(Integer.valueOf(12), false));

		verify(dispatcher).suspend(eq(Integer.valueOf(12)), eq(IEventDispatcher.EVENT_LEVEL_DEFAULT), eq((long)IEventDispatcher.NO_TIMEOUT));
	}

	@Test
	public void shouldReturnNullWhenResponseHasNoValue() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		browserAnswersSuspendWith(endpoint, "{\"smsgid\":14}");

		assertNull(endpoint.waitResponse(Integer.valueOf(14), true));
	}

	@Test
	public void shouldThrowErrorThatHappenedInBrowser() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		browserAnswersSuspendWith(endpoint, "{\"smsgid\":13,\"ret\":\"x\",\"err\":\"boom in browser\"}");

		RuntimeException failure = assertThrows(RuntimeException.class, () -> endpoint.waitResponse(Integer.valueOf(13), true));

		assertEquals("boom in browser", failure.getMessage());
	}

	@Test
	public void shouldCancelWaitingWhenEndpointWasClosedMeanwhile() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		doAnswer(invocation -> {
			endpoint.closeSession(); // the browser went away while waiting
			return null;
		}).when(dispatcher).suspend(any(), anyInt(), anyLong());

		assertThrows(CancellationException.class, () -> endpoint.waitResponse(Integer.valueOf(15), true));
	}

	@Test
	public void shouldFailWhenNoResponseCameWhileEndpointIsStillOpen() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();

		RuntimeException failure = assertThrows(RuntimeException.class, () -> endpoint.waitResponse(Integer.valueOf(16), true));

		assertTrue(failure.getMessage().startsWith("Unexpected: Incorrect return value (0"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// SVY-21998: text from the browser must not forge log lines or flood the log

	@Test
	public void shouldLogMessageForUnboundWindowOnOneCappedLine() throws Exception
	{
		TestEndpoint endpoint = startedEndpoint();
		endpoint.closeSession();
		String msg = "start\r\nFORGED 2026 ERROR " + "x".repeat(500);

		try (LogCapture capture = new LogCapture(WebsocketEndpoint.class.getCanonicalName()))
		{
			endpoint.incoming(msg, true);

			assertEquals(1, capture.messages().size());
			String logged = capture.messages().get(0);
			assertTrue(logged.startsWith("incomming message start\\r\\nFORGED 2026 ERROR "));
			assertTrue(logged.endsWith("...(truncated, " + (msg.length() + 2) + " chars total) but the window is already unbinded"));
			assertFalse(logged.contains("\r") || logged.contains("\n"));
			assertFalse(logged.contains("x".repeat(400)));
		}
	}
}
