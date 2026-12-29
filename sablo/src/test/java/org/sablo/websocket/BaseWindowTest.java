/*
 * Copyright (C) 2016 Servoy BV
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONString;
import org.json.JSONStringer;
import org.json.JSONWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sablo.Container;
import org.sablo.WebComponent;
import org.sablo.specification.PropertyDescriptionBuilder;
import org.sablo.specification.WebObjectApiFunctionDefinition;
import org.sablo.specification.WebObjectSpecification;
import org.sablo.specification.property.IBrowserConverterContext;
import org.sablo.specification.property.types.StringPropertyType;
import org.sablo.websocket.impl.ClientService;
import org.sablo.websocket.utils.JSONUtils;
import org.sablo.websocket.utils.JSONUtils.ChangesToJSONConverter;
import org.sablo.websocket.utils.JSONUtils.FullValueToJSONConverter;
import org.sablo.websocket.utils.JSONUtils.IToJSONConverter;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;

import jakarta.websocket.CloseReason;

/**
 * Unit tests for {@link BaseWindow}: the endpoint handling, what is sent to the browser (and when) for changes, service calls and component api calls,
 * and the bookkeeping of delayed / async calls.<br/>
 * The browser side is a mocked {@link IWebsocketEndpoint} that records every text that would be sent. The {@link ClientSideWindowState} is a mock
 * as well (through the {@link #newWindow()} seam), so no spec providers or other statics are needed.
 *
 * @author rgansevles
 *
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings("nls")
public class BaseWindowTest
{
	@Mock
	private IWebsocketSession websocketSessionMock;

	@Mock
	private IWebsocketEndpoint websocketEndpointMock;

	private final ClientSideWindowState stateMock = mock(ClientSideWindowState.class);

	/** what the browser got, in order (the message numbers are in {@link #sentNumbers}) */
	private final List<String> sentTexts = new ArrayList<>();
	private final List<Integer> sentNumbers = new ArrayList<>();

	private boolean formResolved = true;
	private Container formContainerOfComponents = null;

	private BaseWindow window;

	@BeforeEach
	public void setUp() throws Exception
	{
		when(websocketSessionMock.getSessionKey()).thenReturn(new WebsocketSessionKey("http-session", 3));
		when(websocketEndpointMock.hasSession()).thenReturn(Boolean.TRUE);
		doAnswer(invocation -> {
			sentNumbers.add(invocation.getArgument(0));
			sentTexts.add(invocation.getArgument(1));
			return null;
		}).when(websocketEndpointMock).sendText(anyInt(), anyString());
		window = newWindow();
	}

	/** A window whose client side state is a mock; form resolving and the form container of components can be steered from the test. */
	private BaseWindow newWindow()
	{
		return new BaseWindow(websocketSessionMock, 42, "test")
		{
			@Override
			protected ClientSideWindowState createClientSideWindowState()
			{
				return stateMock;
			}

			@Override
			protected boolean isFormResolved(Container formContainer)
			{
				return formResolved;
			}

			@Override
			protected Container getFormContainer(WebComponent component)
			{
				return formContainerOfComponents;
			}
		};
	}

	private void connect()
	{
		window.setEndpoint(websocketEndpointMock);
	}

	private static TypedDataWithChangeInfo typedData(Map<String, Object> content)
	{
		return new TypedDataWithChangeInfo(content, null, Set.of());
	}

	private ClientService service(String scriptingName)
	{
		ClientService service = mock(ClientService.class);
		WebObjectSpecification specification = mock(WebObjectSpecification.class);
		when(service.getScriptingName()).thenReturn(scriptingName);
		when(service.getSpecification()).thenReturn(specification);
		when(service.getAndClearChanges()).thenReturn(typedData(new HashMap<>()));
		return service;
	}

	/** makes the mocked service write {"key":value} as its properties */
	private static void servicePropertiesWrite(ClientService service, String key, Object value)
	{
		doAnswer(invocation -> {
			JSONWriter w = invocation.getArgument(2);
			w.key(key).value(value);
			return null;
		}).when(service).writeProperties(any(), any(), any(), any());
	}

	private Container form(String name)
	{
		Container form = mock(Container.class);
		when(form.getName()).thenReturn(name);
		return form;
	}

	private WebComponent receiver(Container form, String name)
	{
		WebComponent component = mock(WebComponent.class);
		when(component.getName()).thenReturn(name);
		when(component.getParent()).thenReturn(form);
		return component;
	}

	private void assertSent(int index, String expectedJson) throws Exception
	{
		JSONAssert.assertEquals(expectedJson, sentTexts.get(index), JSONCompareMode.LENIENT);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// endpoint handling

	@Test
	public void shouldSetAndClearEndpoint() throws Exception
	{
		Mockito.when(websocketEndpointMock.hasSession()).thenReturn(Boolean.TRUE);
		BaseWindow window = new BaseWindow(websocketSessionMock, 42, "test");

		assertFalse(window.hasEndpoint());

		window.setEndpoint(websocketEndpointMock);

		assertTrue(window.hasEndpoint());
		assertSame(window.getEndpoint(), websocketEndpointMock);

		window.setEndpoint(null);

		assertFalse(window.hasEndpoint());
	}

	@Test
	public void shouldKeepLastEndpoint() throws Exception
	{
		BaseWindow window = new BaseWindow(websocketSessionMock, 42, "test");

		IWebsocketEndpoint endpoint2 = Mockito.mock(IWebsocketEndpoint.class);
		Mockito.when(endpoint2.hasSession()).thenReturn(Boolean.TRUE);
		IWebsocketEndpoint endpoint3 = Mockito.mock(IWebsocketEndpoint.class);
		Mockito.when(endpoint3.hasSession()).thenReturn(Boolean.TRUE);

		window.setEndpoint(websocketEndpointMock);
		window.setEndpoint(endpoint2);

		assertTrue(window.hasEndpoint());
		assertSame(window.getEndpoint(), endpoint2);

		window.setEndpoint(endpoint3);

		assertTrue(window.hasEndpoint());
		assertSame(window.getEndpoint(), endpoint3);

		window.setEndpoint(null); // clear endpoint1

		assertTrue(window.hasEndpoint());
		assertSame(window.getEndpoint(), endpoint3);

		window.setEndpoint(null); // clear endpoint2

		assertTrue(window.hasEndpoint());
		assertSame(window.getEndpoint(), endpoint3);

		window.setEndpoint(null);

		assertFalse(window.hasEndpoint());
	}

	@Test
	public void shouldPingOldEndpointWhenItIsReplacedAndIgnoreFailureOfThat() throws Exception
	{
		IWebsocketEndpoint replacement = mock(IWebsocketEndpoint.class);
		connect();
		doThrow(new IOException("expected by the test")).when(websocketEndpointMock).sendText("p");

		window.setEndpoint(replacement);

		verify(websocketEndpointMock).sendText("p");
		assertSame(replacement, window.getEndpoint());
	}

	@Test
	public void shouldTellSessionWhenLastEndpointIsGone()
	{
		connect();

		window.setEndpoint(null);

		verify(websocketSessionMock).updateLastAccessed(window);
	}

	@Test
	public void shouldExposeIdentityAndDelegateToState()
	{
		assertEquals(42, window.getNr());
		assertEquals("test", window.getName());
		assertSame(websocketSessionMock, window.getSession());
		assertNull(window.getForm("anyForm"));
		when(stateMock.getCurrentFormUrl()).thenReturn("form.html");

		assertEquals("form.html", window.getCurrentFormUrl());
		window.setCurrentFormUrl("other.html");
		Container container = mock(Container.class);
		window.registerContainer(container);
		window.unregisterContainer(container);

		verify(stateMock).setCurrentFormUrl("other.html");
		verify(stateMock).putUsedContainer(container);
		verify(stateMock).removeUsedContainer(container);
	}

	@Test
	public void shouldReportPingTimeOfEndpoint()
	{
		assertEquals(0, window.getLastPingTime());
		when(websocketEndpointMock.getLastPingTime()).thenReturn(1234L);
		connect();

		assertEquals(1234L, window.getLastPingTime());
	}

	@Test
	public void shouldNumberMessagesAndWrapAfterThousand()
	{
		assertEquals(1, window.getNextMessageNumber());
		assertEquals(2, window.getNextMessageNumber());
		for (int i = 3; i <= 1000; i++)
		{
			assertEquals(i, window.getNextMessageNumber());
		}

		assertEquals(1, window.getNextMessageNumber());
	}

	@Test
	public void shouldCloseCancelAndDisposeThroughEndpoint()
	{
		window.cancelSession("nobody there"); // no endpoint: nothing happens
		window.closeSession();
		window.dispose();
		connect();

		window.cancelSession("because");
		window.closeSession();
		window.dispose();

		verify(websocketEndpointMock).cancelSession("because");
		verify(websocketEndpointMock).closeSession();
		verify(websocketEndpointMock).closeSession(argThat((CloseReason reason) -> reason.getCloseCode() == CloseReason.CloseCodes.GOING_AWAY));
		verify(stateMock, times(2)).dispose();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// opening a browser window

	@Test
	public void shouldSendWindowNumberToFreshBrowserWindow() throws Exception
	{
		connect();

		window.onOpen(null);

		assertEquals(1, sentTexts.size());
		JSONAssert.assertEquals("{\"msg\":{\"clientnr\":\"3\",\"windownr\":\"42\"}}", sentTexts.get(0), JSONCompareMode.STRICT);
		verify(stateMock).handleFreshBrowserWindowConnected();
	}

	@Test
	public void shouldSendCurrentStateOfUsedServicesToFreshBrowserWindow() throws Exception
	{
		ClientService service = service("svc");
		when(service.getProperties()).thenReturn(typedData(new HashMap<>(Map.of("a", Integer.valueOf(1)))));
		servicePropertiesWrite(service, "a", Integer.valueOf(1));
		when(websocketSessionMock.getServices()).thenReturn(List.of(service));
		connect();

		window.onOpen(Map.of());

		assertEquals(2, sentTexts.size()); // window number, then the services
		JSONAssert.assertEquals("{\"msg\":{\"services\":{\"svc\":{\"a\":1}}}}", sentTexts.get(1), JSONCompareMode.STRICT);
	}

	@Test
	public void shouldNotSendAnythingWhenReconnectingInSync() throws Exception
	{
		connect();

		window.onOpen(Map.of("lastServerMessageNumber", List.of("0")));

		assertTrue(sentTexts.isEmpty());
		verify(websocketEndpointMock, never()).cancelSession(anyString());
		verify(stateMock).handleBrowserReconnected();
		verify(stateMock, never()).handleFreshBrowserWindowConnected();
	}

	@Test
	public void shouldCancelSessionWhenReconnectingOutOfSync()
	{
		connect();

		window.onOpen(Map.of("lastServerMessageNumber", List.of("5")));

		verify(websocketEndpointMock).cancelSession(IWebsocketEndpoint.CLOSE_REASON_CLIENT_OUT_OF_SYNC);
		verify(stateMock).handleBrowserReconnected();
	}

	@Test
	public void shouldTreatAmbiguousReconnectInfoAsFreshWindow()
	{
		connect();

		window.onOpen(Map.of("lastServerMessageNumber", List.of("1", "2")));

		assertEquals(1, sentTexts.size());
		verify(stateMock).handleFreshBrowserWindowConnected();
	}

	@Test
	public void shouldSurviveOpenWithoutEndpoint()
	{
		window.onOpen(null); // the window number can't be sent; that is only logged

		assertTrue(sentTexts.isEmpty());
		verify(stateMock, never()).handleFreshBrowserWindowConnected();
	}

	@Test
	public void shouldRefuseToSendWindowNumberWhenItIsNotSet()
	{
		BaseWindow unnumbered = new BaseWindow(websocketSessionMock, -1, "test");

		assertThrows(IllegalStateException.class, unnumbered::sendWindowNr);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// sending changes

	@Test
	public void shouldSendNothingWhenThereAreNoChanges() throws Exception
	{
		connect();

		window.sendChanges();
		window.flush();

		assertTrue(sentTexts.isEmpty());
	}

	@Test
	public void shouldFailToSendChangesWithoutEndpoint()
	{
		assertThrows(IOException.class, window::sendChanges);
	}

	@Test
	public void shouldSendChangesOfChangedVisibleContainersOnly() throws Exception
	{
		Container changed = form("changedForm");
		when(changed.isChanged()).thenReturn(Boolean.TRUE, Boolean.FALSE); // after it was written it is no longer changed
		when(changed.isVisible()).thenReturn(Boolean.TRUE);
		doAnswer(invocation -> {
			JSONWriter w = invocation.getArgument(0);
			w.key(invocation.<String> getArgument(1)).object().key("text").value("new").endObject();
			return null;
		}).when(changed).writeAllComponentsChanges(any(), any(), any());
		Container hidden = form("hiddenForm");
		when(hidden.isChanged()).thenReturn(Boolean.TRUE);
		when(hidden.isVisible()).thenReturn(Boolean.FALSE);
		Container unchanged = form("unchangedForm");
		when(unchanged.isChanged()).thenReturn(Boolean.FALSE);
		when(unchanged.isVisible()).thenReturn(Boolean.TRUE);
		when(stateMock.getUsedContainers()).thenReturn(new LinkedHashSet<>(List.of(hidden, changed, unchanged)));
		connect();

		window.sendChanges();

		assertEquals(1, sentTexts.size());
		JSONAssert.assertEquals("{\"msg\":{\"forms\":{\"changedForm\":{\"text\":\"new\"}}}}", sentTexts.get(0), JSONCompareMode.STRICT);
		verify(hidden, never()).writeAllComponentsChanges(any(), any(), any());
		verify(unchanged, never()).writeAllComponentsChanges(any(), any(), any());
	}

	@Test
	public void shouldWriteComponentChangesOfVisibleChangedContainersToWriter() throws Exception
	{
		Container changed = form("changedForm");
		when(changed.isChanged()).thenReturn(Boolean.TRUE);
		when(changed.isVisible()).thenReturn(Boolean.TRUE);
		doAnswer(invocation -> {
			JSONWriter w = invocation.getArgument(0);
			w.key(invocation.<String> getArgument(1)).object().endObject();
			return null;
		}).when(changed).writeAllComponentsChanges(any(), any(), any());
		when(stateMock.getUsedContainers()).thenReturn(new LinkedHashSet<>(List.of(changed)));
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = window.writeAllComponentsChanges(w, "forms", ChangesToJSONConverter.INSTANCE);
		w.endObject();

		assertTrue(written);
		JSONAssert.assertEquals("{\"forms\":{\"changedForm\":{}}}", w.toString(), JSONCompareMode.STRICT);
	}

	@Test
	public void shouldWriteChangesOfServicesThatHaveAny() throws Exception
	{
		ClientService changedService = service("svcA");
		when(changedService.getAndClearChanges()).thenReturn(typedData(new HashMap<>(Map.of("x", Integer.valueOf(1)))));
		servicePropertiesWrite(changedService, "x", Integer.valueOf(1));
		ClientService quietService = service("svcB");
		when(websocketSessionMock.getServices()).thenReturn(List.of(quietService, changedService));
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = window.writeAllServicesChanges(w, "services");
		w.endObject();

		assertTrue(written);
		JSONAssert.assertEquals("{\"services\":{\"svcA\":{\"x\":1}}}", w.toString(), JSONCompareMode.STRICT);
	}

	@Test
	public void shouldWriteNothingWhenNoServiceHasChanges() throws Exception
	{
		ClientService quietService = service("svcA");
		when(websocketSessionMock.getServices()).thenReturn(List.of(quietService));
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = window.writeAllServicesChanges(w, "services");
		w.endObject();

		assertFalse(written);
		assertEquals("{}", w.toString());
	}

	@Test
	public void shouldSendServiceChangesWithTheChanges() throws Exception
	{
		ClientService changedService = service("svcA");
		when(changedService.getAndClearChanges()).thenReturn(typedData(new HashMap<>(Map.of("x", Integer.valueOf(1)))), typedData(new HashMap<>()));
		servicePropertiesWrite(changedService, "x", Integer.valueOf(1));
		when(websocketSessionMock.getServices()).thenReturn(List.of(changedService));
		connect();

		window.sendChanges();

		assertEquals(1, sentTexts.size());
		JSONAssert.assertEquals("{\"msg\":{\"services\":{\"svcA\":{\"x\":1}}}}", sentTexts.get(0), JSONCompareMode.STRICT);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// message writing

	@Test
	public void shouldSendReturnValueOfClientToServerCallOnce() throws Exception
	{
		connect();
		window.setClientToServerCallReturnValueForChanges(new ClientToServerCallReturnValue("result", true, Integer.valueOf(7)));

		window.flush();
		window.flush(); // already sent; nothing is left

		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"cmsgid\":7,\"ret\":\"result\"}");
	}

	@Test
	public void shouldSendErrorOfClientToServerCallAsException() throws Exception
	{
		connect();
		window.setClientToServerCallReturnValueForChanges(new ClientToServerCallReturnValue("it failed", false, Integer.valueOf(8)));

		window.flush();

		assertSent(0, "{\"cmsgid\":8,\"exception\":\"it failed\"}");
	}

	@Test
	public void shouldNumberSentMessagesInOrder() throws Exception
	{
		connect();

		window.setClientToServerCallReturnValueForChanges(new ClientToServerCallReturnValue("a", true, Integer.valueOf(1)));
		window.flush();
		window.setClientToServerCallReturnValueForChanges(new ClientToServerCallReturnValue("b", true, Integer.valueOf(2)));
		window.flush();

		assertEquals(List.of(Integer.valueOf(1), Integer.valueOf(2)), sentNumbers);
	}

	@Test
	public void shouldNotRequireEndpointWhenThereIsNothingToSend() throws Exception
	{
		window.flush();

		assertTrue(sentTexts.isEmpty());
	}

	@Test
	public void shouldFailToSendPendingContentWithoutEndpoint()
	{
		window.setClientToServerCallReturnValueForChanges(new ClientToServerCallReturnValue("a", true, Integer.valueOf(1)));

		assertThrows(IOException.class, window::flush);
	}

	@Test
	public void shouldSendAgainWhenWritingMakesNewChangesAndStopAtTheLimit() throws Exception
	{
		connect();
		AtomicInteger remaining = new AtomicInteger(2);
		IToJSONWriter<IBrowserConverterContext> writer = new IToJSONWriter<>()
		{
			@Override
			public boolean writeJSONContent(JSONWriter w, String keyInParent, IToJSONConverter<IBrowserConverterContext> converter) throws JSONException
			{
				JSONUtils.addKeyIfPresent(w, keyInParent);
				w.value("first");
				return true;
			}

			@Override
			public boolean checkForAndWriteAnyUnexpectedRemainingChanges(JSONStringer w, String keyInParent,
				IToJSONConverter<IBrowserConverterContext> converter)
			{
				JSONUtils.addKeyIfPresent(w, keyInParent);
				w.value("again");
				return remaining.getAndDecrement() > 0;
			}
		};

		window.sendAsyncMessage(writer, FullValueToJSONConverter.INSTANCE);

		assertEquals(3, sentTexts.size()); // the message and 2 follow-ups for changes that came up while writing
		assertSent(0, "{\"msg\":\"first\"}");
		assertSent(1, "{\"msg\":\"again\"}");
	}

	@Test
	public void shouldGiveUpWhenWritingKeepsMakingNewChanges() throws Exception
	{
		connect();
		IToJSONWriter<IBrowserConverterContext> neverSettles = new IToJSONWriter<>()
		{
			@Override
			public boolean writeJSONContent(JSONWriter w, String keyInParent, IToJSONConverter<IBrowserConverterContext> converter) throws JSONException
			{
				JSONUtils.addKeyIfPresent(w, keyInParent);
				w.value("first");
				return true;
			}

			@Override
			public boolean checkForAndWriteAnyUnexpectedRemainingChanges(JSONStringer w, String keyInParent,
				IToJSONConverter<IBrowserConverterContext> converter)
			{
				JSONUtils.addKeyIfPresent(w, keyInParent);
				w.value("again");
				return true;
			}
		};

		window.sendAsyncMessage(neverSettles, FullValueToJSONConverter.INSTANCE);

		assertEquals(6, sentTexts.size()); // the message plus at most 5 follow-ups (see sablo.conversions.to.client.matjguci)
	}

	@Test
	public void shouldSendOnlyTheGivenMessage() throws Exception
	{
		connect();
		window.setClientToServerCallReturnValueForChanges(new ClientToServerCallReturnValue("pending", true, Integer.valueOf(1)));
		IToJSONWriter<IBrowserConverterContext> writer = new SimpleToJSONWriter<>()
		{
			@Override
			public boolean writeJSONContent(JSONWriter w, String keyInParent, IToJSONConverter<IBrowserConverterContext> converter) throws JSONException
			{
				w.key("only").value("this");
				return true;
			}
		};

		String text = window.sendOnlyThisMessageInternal(writer, FullValueToJSONConverter.INSTANCE);

		assertEquals("{\"only\":\"this\"}", text);
		assertEquals(1, sentTexts.size());
		window.flush(); // what was pending before is still there
		assertEquals(2, sentTexts.size());
		assertSent(1, "{\"cmsgid\":1,\"ret\":\"pending\"}");
	}

	@Test
	public void shouldSendNothingWhenOnlyThisMessageHasNoContent() throws Exception
	{
		connect();
		IToJSONWriter<IBrowserConverterContext> empty = new SimpleToJSONWriter<>()
		{
			@Override
			public boolean writeJSONContent(JSONWriter w, String keyInParent, IToJSONConverter<IBrowserConverterContext> converter) throws JSONException
			{
				return false;
			}
		};

		assertNull(window.sendOnlyThisMessageInternal(null, FullValueToJSONConverter.INSTANCE));
		assertNull(window.sendOnlyThisMessageInternal(empty, FullValueToJSONConverter.INSTANCE));
		assertTrue(sentTexts.isEmpty());
	}

	@Test
	public void shouldFailToSendOnlyThisMessageWithoutEndpoint()
	{
		IToJSONWriter<IBrowserConverterContext> writer = new SimpleToJSONWriter<>()
		{
			@Override
			public boolean writeJSONContent(JSONWriter w, String keyInParent, IToJSONConverter<IBrowserConverterContext> converter) throws JSONException
			{
				return true;
			}
		};

		assertThrows(IOException.class, () -> window.sendOnlyThisMessageInternal(writer, FullValueToJSONConverter.INSTANCE));
	}

	@Test
	public void shouldNotWaitForResponseWhenSyncMessageHasNoContent() throws Exception
	{
		connect();

		Object result = window.sendSyncMessage(null, FullValueToJSONConverter.INSTANCE, false);

		assertNull(result);
		verify(websocketEndpointMock, never()).waitResponse(any(), anyBoolean());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// service calls

	@Test
	public void shouldSendQueuedAsyncServiceCallsOnNextMessage() throws Exception
	{
		ClientService service = service("svc");
		connect();

		window.executeAsyncServiceCall(service, "doIt", null, null);
		assertTrue(sentTexts.isEmpty()); // queued, not sent yet
		window.flush();
		window.flush(); // the queue was emptied

		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"doIt\"}]}");
	}

	@Test
	public void shouldSendArgumentsOfServiceCalls() throws Exception
	{
		ClientService service = service("svc");
		connect();

		window.executeAsyncServiceCall(service, "doIt", new Object[] { "text", Integer.valueOf(5) }, null);
		window.flush();

		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"doIt\",\"args\":[\"text\",5]}]}");
	}

	@Test
	public void shouldMarkPreDataServiceCalls() throws Exception
	{
		ClientService service = service("svc");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setPreDataServiceCall(true);
		WebObjectSpecification specification = service.getSpecification();
		when(specification.getApiFunction("doIt")).thenReturn(api);
		connect();

		window.executeAsyncServiceCall(service, "doIt", null, null);
		window.flush();

		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"doIt\",\"pre_data_service_call\":true}]}");
	}

	@Test
	public void shouldSendAsyncNowServiceCallWithoutOtherPendingCalls() throws Exception
	{
		ClientService service = service("svc");
		connect();
		window.executeAsyncServiceCall(service, "queued", null, null);

		window.executeAsyncNowServiceCall(service, "now", null, null, false);

		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"now\"}]}");
		window.flush(); // the queued call goes out later
		assertSent(1, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"queued\"}]}");
	}

	@Test
	public void shouldSendAsyncNowServiceCallTogetherWithOtherPendingCallsWhenAsked() throws Exception
	{
		ClientService service = service("svc");
		connect();
		window.executeAsyncServiceCall(service, "queued", null, null);

		window.executeAsyncNowServiceCall(service, "now", null, null, true);

		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"queued\"},{\"name\":\"svc\",\"call\":\"now\"}]}");
	}

	@Test
	public void shouldSendChangesOfServiceWithAsyncNowCall() throws Exception
	{
		ClientService service = service("svc");
		when(service.getAndClearChanges()).thenReturn(typedData(new HashMap<>(Map.of("p", Integer.valueOf(1)))));
		servicePropertiesWrite(service, "p", Integer.valueOf(1));
		connect();

		window.executeAsyncNowServiceCall(service, "now", null, null, false);

		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"now\"}],\"msg\":{\"services\":{\"svc\":{\"p\":1}}}}");
	}

	@Test
	public void shouldOnlyLogWhenAsyncNowServiceCallCannotBeSent()
	{
		ClientService service = service("svc");

		window.executeAsyncNowServiceCall(service, "now", null, null, false); // no endpoint
		window.executeAsyncNowServiceCall(service, "now", null, null, true);

		assertTrue(sentTexts.isEmpty());
	}

	@Test
	public void shouldSendSyncServiceCallAndReturnResponse() throws Exception
	{
		ClientService service = service("svc");
		when(websocketEndpointMock.waitResponse(any(), anyBoolean())).thenReturn("answer");
		connect();

		Object result = window.executeServiceCall(service, "ask", null, null, null, false);

		assertEquals("answer", result);
		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"serviceApis\":[{\"name\":\"svc\",\"call\":\"ask\"}],\"smsgid\":1}");
		verify(websocketEndpointMock).waitResponse(Integer.valueOf(1), false);
	}

	@Test
	public void shouldRetryOnceWhenWaitingForSyncServiceCallResponseFails() throws Exception
	{
		ClientService service = service("svc");
		when(websocketEndpointMock.waitResponse(any(), anyBoolean())).thenThrow(new TimeoutException("expected by the test"));
		connect();

		Object result = window.executeServiceCall(service, "ask", null, null, null, false);

		// the retry has nothing left to send (the call was sent by the first attempt), so there is nothing to wait for
		assertNull(result);
		verify(websocketEndpointMock, times(1)).waitResponse(any(), anyBoolean());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// component api calls

	@Test
	public void shouldSendSyncApiCallAndReturnConvertedResponse() throws Exception
	{
		Container form = form("form1");
		WebComponent receiver = receiver(form, "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("getText");
		api.setReturnType(new PropertyDescriptionBuilder().withName("return").withType(StringPropertyType.INSTANCE).build());
		when(websocketEndpointMock.waitResponse(any(), anyBoolean())).thenReturn("hello");
		connect();

		Object result = window.invokeApi(receiver, api, new Object[0]);

		assertEquals("hello", result);
		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"componentApis\":[{\"form\":\"form1\",\"bean\":\"comp1\",\"api\":\"getText\"}],\"smsgid\":1}");
	}

	@Test
	public void shouldReturnNothingForSyncApiWithoutReturnType() throws Exception
	{
		WebComponent receiver = receiver(form("form1"), "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.addParameter(new PropertyDescriptionBuilder().withName("text").withType(StringPropertyType.INSTANCE).build()); // arguments need a defined parameter
		when(websocketEndpointMock.waitResponse(any(), anyBoolean())).thenReturn("ignored");
		connect();

		assertNull(window.invokeApi(receiver, api, new Object[] { "arg" }));

		assertSent(0, "{\"componentApis\":[{\"form\":\"form1\",\"bean\":\"comp1\",\"api\":\"doIt\",\"args\":[\"arg\"]}]}");
	}

	@Test
	public void shouldNotFailSyncApiWhenEndpointIsGone()
	{
		WebComponent receiver = receiver(form("form1"), "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");

		// when there is no endpoint the call waits 4 seconds before it retries; with the interrupt flag set that wait ends right away
		Thread.currentThread().interrupt();

		// only logged, the caller does not get an exception for a window that has no browser connected
		assertDoesNotThrow(() -> assertNull(window.invokeApi(receiver, api, new Object[0])));
		assertFalse(Thread.currentThread().isInterrupted()); // the interrupted sleep consumed the flag
	}

	@Test
	public void shouldQueueAsyncApiCallsUntilNextMessage() throws Exception
	{
		WebComponent receiver = receiver(form("form1"), "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setAsync(true);
		connect();

		assertNull(window.invokeApi(receiver, api, new Object[0]));
		assertTrue(sentTexts.isEmpty());
		window.flush();

		assertEquals(1, sentTexts.size());
		// async calls are always sent after the model changes (even if there are none), so the browser applies those first
		assertSent(0, "{\"componentApis\":[{\"form\":\"form1\",\"bean\":\"comp1\",\"api\":\"doIt\",\"async\":true}],\"msg\":{}}");
	}

	@Test
	public void shouldDiscardPreviouslyQueuedSimilarCalls() throws Exception
	{
		WebComponent receiver = receiver(form("form1"), "comp1");
		WebObjectApiFunctionDefinition focus = new WebObjectApiFunctionDefinition("requestFocus");
		focus.setAsync(true);
		focus.setDiscardPreviouslyQueuedSimilarCalls(true);
		focus.addParameter(new PropertyDescriptionBuilder().withName("text").withType(StringPropertyType.INSTANCE).build()); // arguments need a defined parameter
		WebObjectApiFunctionDefinition other = new WebObjectApiFunctionDefinition("other");
		other.setAsync(true);
		connect();

		window.invokeApi(receiver, focus, new Object[] { "first" });
		window.invokeApi(receiver, other, new Object[0]);
		window.invokeApi(receiver, focus, new Object[] { "second" });
		window.flush();

		String text = sentTexts.get(0);
		assertFalse(text.contains("first"));
		assertTrue(text.contains("second"));
		assertTrue(text.contains("other"));
	}

	@Test
	public void shouldSendAsyncNowApiCallRightAway() throws Exception
	{
		WebComponent receiver = receiver(form("form1"), "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setAsyncNow(true);
		connect();

		assertNull(window.invokeApi(receiver, api, new Object[0]));

		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"componentApis\":[{\"form\":\"form1\",\"bean\":\"comp1\",\"api\":\"doIt\",\"asyncNow\":true}]}");
	}

	@Test
	public void shouldAddCallContributionsToTheCall() throws Exception
	{
		WebComponent receiver = receiver(form("form1"), "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setAsync(true);
		JSONString contribution = () -> "{\"extra\":true}";
		connect();

		window.invokeApi(receiver, api, new Object[0], Map.of("contrib", contribution));
		window.flush();

		assertSent(0, "{\"componentApis\":[{\"api\":\"doIt\",\"contrib\":{\"extra\":true}}]}");
	}

	@Test
	public void shouldWriteEmptyCallForComponentThatIsNotInAFormAnymore() throws Exception
	{
		WebComponent orphan = receiver(null, "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setAsync(true);
		connect();

		window.invokeApi(orphan, api, new Object[0]);
		window.flush();

		assertSent(0, "{\"componentApis\":[{}]}");
	}

	@Test
	public void shouldKeepApiCallsThatWaitForTheFormUntilItIsResolved() throws Exception
	{
		Container form = form("form1");
		formContainerOfComponents = form;
		WebComponent receiver = receiver(form, "comp1");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setDelayUntilFormLoads(true);
		connect();

		assertNull(window.invokeApi(receiver, api, new Object[0]));
		formResolved = false;
		window.flush();

		assertTrue(sentTexts.isEmpty()); // the form is not there yet
		assertTrue(window.hasPendingDelayedCalls(form));
		assertFalse(window.hasPendingDelayedCalls(form("otherForm")));

		formResolved = true;
		window.flush();

		assertEquals(1, sentTexts.size());
		assertSent(0, "{\"componentApis\":[{\"form\":\"form1\",\"bean\":\"comp1\",\"api\":\"doIt\",\"delayUntilFormLoads\":true}]}");
		assertFalse(window.hasPendingDelayedCalls(form));
	}

	@Test
	public void shouldDropDelayedCallsOfForm() throws Exception
	{
		Container form1 = form("form1");
		Container form2 = form("form2");
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setDelayUntilFormLoads(true);
		formResolved = false;
		connect();
		formContainerOfComponents = form1;
		window.invokeApi(receiver(form1, "comp1"), api, new Object[0]);
		formContainerOfComponents = form2;
		window.invokeApi(receiver(form2, "comp2"), api, new Object[0]);

		window.clearAllDelayedCallsToForm("form1");

		assertFalse(window.hasPendingDelayedCalls(form1));
		assertTrue(window.hasPendingDelayedCalls(form2));
	}

	@Test
	public void shouldClassifyApiCallsOnReturnType() throws Exception
	{
		WebObjectApiFunctionDefinition api = new WebObjectApiFunctionDefinition("doIt");
		api.setAsync(true);
		api.setAsyncNow(true);
		api.setDelayUntilFormLoads(true);

		assertTrue(BaseWindow.isAsyncApiCall(api));
		assertTrue(BaseWindow.isAsyncNowApiCall(api));
		assertTrue(BaseWindow.isDelayedApiCall(api));

		// anything that returns a value has to be called synchronously
		api.setReturnType(new PropertyDescriptionBuilder().withName("return").withType(StringPropertyType.INSTANCE).build());

		assertFalse(BaseWindow.isAsyncApiCall(api));
		assertFalse(BaseWindow.isAsyncNowApiCall(api));
		assertFalse(BaseWindow.isDelayedApiCall(api));
	}
}
