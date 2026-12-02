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

package org.sablo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sablo.websocket.GetHttpSessionConfigurator;
import org.sablo.websocket.IWebsocketSessionFactory;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Unit tests for the parts of {@link WebEntry} that do not touch the static spec providers or the websocket session manager: the settings, the contribution
 * filters and what {@code doFilter} does with a request.<br/>
 * {@code init} and {@code destroy} are not tested here: they start up and tear down those statics ({@code destroy} even stops the endpoint pinger thread for the
 * rest of the JVM). The rendering of the index page is left to the tests of the {@link IndexPageEnhancer}.
 */
@SuppressWarnings("nls")
public class WebEntryTest
{
	private final HttpServletRequest request = mock(HttpServletRequest.class);
	private final HttpServletResponse response = mock(HttpServletResponse.class);
	private final FilterChain chain = mock(FilterChain.class);
	private final HttpSession session = mock(HttpSession.class);

	private TestEntry entry;

	private static class TestEntry extends WebEntry
	{
		TestEntry()
		{
			super("entry-test-type");
		}

		@Override
		public String[] getWebComponentBundleNames()
		{
			return new String[] { "components" };
		}

		@Override
		public String[] getServiceBundleNames()
		{
			return new String[] { "services" };
		}

		@Override
		protected IWebsocketSessionFactory createSessionFactory()
		{
			return mock(IWebsocketSessionFactory.class);
		}

		@Override
		public JSONObject filterContributionEntry(JSONObject contributionEntry)
		{
			return contributionEntry; // left open by WebEntry, not part of what is tested here
		}

		@Override
		public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain filterChain) throws IOException
		{
			// only the 8 argument doFilter of the WebEntry is under test
		}
	}

	@BeforeEach
	public void setUp()
	{
		entry = new TestEntry();
		when(request.getSession()).thenReturn(session);
		when(request.getMethod()).thenReturn("GET");
		when(request.getServletPath()).thenReturn("/other.html");
	}

	private void doFilter() throws Exception
	{
		entry.doFilter(request, response, chain, List.of(), List.of(), List.of(), Map.of(), "nonce");
	}

	@Test
	public void shouldKnowItsSettings()
	{
		assertEquals("entry-test-type", entry.getEndpointType());
		assertArrayEquals(new String[] { "components" }, entry.getWebComponentBundleNames());
		assertArrayEquals(new String[] { "services" }, entry.getServiceBundleNames());
	}

	@Test
	public void shouldNotFilterContributionsByDefault()
	{
		List<String> css = List.of("a.css");
		List<String> js = List.of("a.js");

		assertSame(css, entry.filterCSSContributions(css));
		assertSame(js, entry.filterJSContributions(js));
	}

	@Test
	public void shouldOnlyFindIndexPageForIndexHtml() throws Exception
	{
		ServletContext context = mock(ServletContext.class);
		URL index = URI.create("http://localhost/index.html").toURL();
		when(request.getServletContext()).thenReturn(context);
		when(context.getResource("/index.html")).thenReturn(index);
		when(request.getServletPath()).thenReturn("/index.html");

		assertSame(index, entry.getIndexPageResource(request));

		when(request.getServletPath()).thenReturn("/other.html");

		assertNull(entry.getIndexPageResource(request));
	}

	@Test
	public void shouldCreateSessionWithShortTimeoutOnFirstRequest() throws Exception
	{
		doFilter();

		verify(session).setMaxInactiveInterval(60); // the websocket connection of the browser should take over the session very soon
		verify(chain).doFilter(request, response);
	}

	@Test
	public void shouldTreatMethodNameCaseInsensitive() throws Exception
	{
		when(request.getMethod()).thenReturn("get");

		doFilter();

		verify(session).setMaxInactiveInterval(60);
	}

	@Test
	public void shouldKeepTimeoutWhenWebsocketWasAlreadyStarted() throws Exception
	{
		when(session.getAttribute(GetHttpSessionConfigurator.WEBSOCKET_STARTED)).thenReturn(Boolean.TRUE);

		doFilter();

		verify(session, never()).setMaxInactiveInterval(anyInt());
		verify(chain).doFilter(request, response);
	}

	@Test
	public void shouldLeaveOtherMethodsAlone() throws Exception
	{
		when(request.getMethod()).thenReturn("POST");

		doFilter();

		verify(request, never()).getSession();
		verifyNoInteractions(session);
		verify(chain).doFilter(request, response);
	}
}
