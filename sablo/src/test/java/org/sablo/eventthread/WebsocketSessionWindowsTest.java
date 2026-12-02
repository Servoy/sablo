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

package org.sablo.eventthread;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sablo.Container;
import org.sablo.specification.IFunctionParameters;
import org.sablo.specification.WebObjectApiFunctionDefinition;
import org.sablo.specification.property.IBrowserConverterContext;
import org.sablo.websocket.ClientToServerCallReturnValue;
import org.sablo.websocket.IClientService;
import org.sablo.websocket.IToJSONWriter;
import org.sablo.websocket.IWebsocketEndpoint;
import org.sablo.websocket.IWebsocketSession;
import org.sablo.websocket.IWindow;

/**
 * Unit tests for {@link WebsocketSessionWindows}, the window that redirects everything to all windows of a session.
 */
@SuppressWarnings({ "nls", "unchecked" })
public class WebsocketSessionWindowsTest
{
	private final IWebsocketSession session = mock(IWebsocketSession.class);
	private final IWindow window1 = mock(IWindow.class);
	private final IWindow window2 = mock(IWindow.class);
	private final IWindow window3 = mock(IWindow.class);

	private WebsocketSessionWindows windows;

	@BeforeEach
	public void setUp()
	{
		doReturn(List.of(window1, window2, window3)).when(session).getWindows();
		windows = new WebsocketSessionWindows(session);
	}

	@Test
	public void shouldHaveFixedAnswersForWindowSpecificQuestions()
	{
		assertSame(session, windows.getSession());
		assertNull(windows.getForm("any"));
		assertNull(windows.getCurrentFormUrl());
		assertNull(windows.getName());
		assertEquals(-1, windows.getNr());
		assertTrue(windows.hasEndpoint());
		assertFalse(windows.writeAllComponentsChanges(null, null, null));
	}

	@Test
	public void shouldRefuseCallsThatMakeNoSenseForAllWindows()
	{
		assertThrows(IllegalStateException.class, () -> windows.setEndpoint(mock(IWebsocketEndpoint.class)));
		assertThrows(IllegalStateException.class, windows::getNextMessageNumber);
	}

	@Test
	public void shouldIgnoreCallsThatAreWindowSpecific()
	{
		windows.setCurrentFormUrl("form.html");
		windows.registerContainer(mock(Container.class));
		windows.onOpen(java.util.Map.of());
		windows.setClientToServerCallReturnValueForChanges(mock(ClientToServerCallReturnValue.class));

		verifyNoInteractions(window1, window2, window3);
	}

	@Test
	public void shouldReturnEndpointOfFirstWindow()
	{
		IWebsocketEndpoint endpoint = mock(IWebsocketEndpoint.class);
		when(window1.getEndpoint()).thenReturn(endpoint);

		assertSame(endpoint, windows.getEndpoint());
	}

	@Test
	public void shouldFailToGetEndpointWhenSessionHasNoWindows()
	{
		IWebsocketSession emptySession = mock(IWebsocketSession.class);
		doReturn(List.of()).when(emptySession).getWindows();

		assertThrows(IllegalStateException.class, () -> new WebsocketSessionWindows(emptySession).getEndpoint());
	}

	@Test
	public void shouldReturnLatestPingTimeOfAllWindows()
	{
		when(window1.getLastPingTime()).thenReturn(100L);
		when(window2.getLastPingTime()).thenReturn(300L);
		when(window3.getLastPingTime()).thenReturn(200L);

		assertEquals(300L, windows.getLastPingTime());
	}

	@Test
	public void shouldRedirectLifecycleCallsToAllWindows() throws Exception
	{
		Container container = mock(Container.class);

		windows.unregisterContainer(container);
		windows.flush();
		windows.sendChanges();
		windows.closeSession();
		windows.cancelSession("because");
		windows.dispose();

		for (IWindow w : List.of(window1, window2, window3))
		{
			verify(w).unregisterContainer(container);
			verify(w).flush();
			verify(w).sendChanges();
			verify(w).closeSession();
			verify(w).cancelSession("because");
			verify(w).dispose();
		}
	}

	@Test
	public void shouldRedirectAsyncServiceCallsToAllWindows()
	{
		IClientService service = mock(IClientService.class);
		IFunctionParameters argumentTypes = mock(IFunctionParameters.class);
		Object[] args = new Object[] { "a", Integer.valueOf(1) };

		windows.executeAsyncServiceCall(service, "fn", args, argumentTypes);
		windows.executeAsyncNowServiceCall(service, "nowFn", args, argumentTypes, true);

		for (IWindow w : List.of(window1, window2, window3))
		{
			verify(w).executeAsyncServiceCall(service, "fn", args, argumentTypes);
			verify(w).executeAsyncNowServiceCall(service, "nowFn", args, argumentTypes, true);
		}
	}

	@Test
	public void shouldCallAllWindowsForSyncServiceCallAndReturnFirstNonNullValue() throws Exception
	{
		IClientService service = mock(IClientService.class);
		WebObjectApiFunctionDefinition api = mock(WebObjectApiFunctionDefinition.class);
		IToJSONWriter<IBrowserConverterContext> writer = mock(IToJSONWriter.class);
		Object[] args = new Object[] { "a" };
		when(window2.executeServiceCall(service, "fn", args, api, writer, false)).thenReturn("second");
		when(window3.executeServiceCall(service, "fn", args, api, writer, false)).thenReturn("third");

		Object result = windows.executeServiceCall(service, "fn", args, api, writer, false);

		assertEquals("second", result);
		verify(window1).executeServiceCall(service, "fn", args, api, writer, false);
		verify(window2).executeServiceCall(service, "fn", args, api, writer, false);
		verify(window3).executeServiceCall(service, "fn", args, api, writer, false); // all windows are called, also after a value was found
	}

	@Test
	public void shouldCallAllWindowsForApiInvokeAndReturnFirstNonNullValue()
	{
		WebObjectApiFunctionDefinition api = mock(WebObjectApiFunctionDefinition.class);
		Object[] args = new Object[] { "a" };
		when(window2.invokeApi(null, api, args)).thenReturn("second");
		when(window3.invokeApi(null, api, args)).thenReturn("third");

		Object result = windows.invokeApi(null, api, args);

		assertEquals("second", result);
		verify(window1).invokeApi(null, api, args);
		verify(window2).invokeApi(null, api, args);
		verify(window3).invokeApi(null, api, args);
	}

	@Test
	public void shouldReturnNullFromServiceAndApiCallsWhenNoWindowHasAValue() throws Exception
	{
		WebObjectApiFunctionDefinition api = mock(WebObjectApiFunctionDefinition.class);

		assertNull(windows.invokeApi(null, api, new Object[0]));
		assertNull(windows.executeServiceCall(mock(IClientService.class), "fn", new Object[0], api, null, false));
	}
}
