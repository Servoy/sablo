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

package org.sablo.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionActivationListener;
import jakarta.servlet.http.HttpSessionEvent;

/**
 * Unit tests for {@link SeparateSessionFilter}: it lets 2 applications (some paths, and all other paths) share one http session without seeing each other's
 * attributes, timeouts and invalidation.<br/>
 * The request wrapper and the session wrapper are private classes, so they are reached the way production code reaches them: through {@code doFilter} and the
 * request that the filter hands to the next filter in the chain. The http session of the container is a mock that really keeps its attributes and timeout.
 */
@SuppressWarnings("nls")
public class SeparateSessionFilterTest
{
	private static final String DATA_ATTRIBUTE = "separateSessionFilter.data";

	private final Map<String, Object> attributes = new ConcurrentHashMap<>();
	private final AtomicInteger originalInterval = new AtomicInteger(1800);
	private final HttpSession original = mock(HttpSession.class);

	@BeforeEach
	public void setUp()
	{
		when(original.getAttribute(anyString())).thenAnswer(invocation -> attributes.get(invocation.<String> getArgument(0)));
		doAnswer(invocation -> {
			attributes.put(invocation.getArgument(0), invocation.getArgument(1));
			return null;
		}).when(original).setAttribute(anyString(), any());
		doAnswer(invocation -> {
			attributes.remove(invocation.<String> getArgument(0));
			return null;
		}).when(original).removeAttribute(anyString());
		when(original.getMaxInactiveInterval()).thenAnswer(invocation -> Integer.valueOf(originalInterval.get()));
		doAnswer(invocation -> {
			originalInterval.set(invocation.<Integer> getArgument(0).intValue());
			return null;
		}).when(original).setMaxInactiveInterval(anyInt());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// helpers

	private static SeparateSessionFilter filterWithPaths(String paths) throws ServletException
	{
		SeparateSessionFilter filter = new SeparateSessionFilter();
		FilterConfig config = mock(FilterConfig.class);
		when(config.getInitParameter("paths")).thenReturn(paths);
		filter.init(config);
		return filter;
	}

	private HttpServletRequest request(String pathInContext)
	{
		return request("/ctx" + pathInContext, pathInContext, null);
	}

	/**
	 * @param requestUri the raw uri of the request (not decoded or normalized)
	 * @param servletPath what the container derived from it: decoded, normalized, without path parameters
	 * @param pathInfo the rest after the servlet path, can be null
	 */
	private HttpServletRequest request(String requestUri, String servletPath, String pathInfo)
	{
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getContextPath()).thenReturn("/ctx");
		when(request.getRequestURI()).thenReturn(requestUri);
		when(request.getServletPath()).thenReturn(servletPath);
		when(request.getPathInfo()).thenReturn(pathInfo);
		when(request.getSession(true)).thenReturn(original);
		when(request.getSession(false)).thenReturn(original);
		return request;
	}

	/** the request that the filter gives to the next filter in the chain */
	private static ServletRequest passedOn(SeparateSessionFilter filter, ServletRequest request) throws Exception
	{
		FilterChain chain = mock(FilterChain.class);
		filter.doFilter(request, mock(ServletResponse.class), chain);
		ArgumentCaptor<ServletRequest> captor = ArgumentCaptor.forClass(ServletRequest.class);
		verify(chain).doFilter(captor.capture(), any());
		return captor.getValue();
	}

	private HttpSession sessionFor(SeparateSessionFilter filter, String pathInContext) throws Exception
	{
		return ((HttpServletRequest)passedOn(filter, request(pathInContext))).getSession();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// filter configuration and wrapping

	@Test
	public void shouldNotWrapRequestsWithoutConfiguredPaths() throws Exception
	{
		HttpServletRequest request = request("/app1/page");

		assertSame(request, passedOn(filterWithPaths(null), request));
		assertSame(request, passedOn(filterWithPaths(""), request));
		assertSame(request, passedOn(filterWithPaths(" : :"), request)); // only empty entries
		assertSame(request, passedOn(new SeparateSessionFilter(), request)); // never initialized
	}

	@Test
	public void shouldNotWrapRequestsThatAreNoHttpRequests() throws Exception
	{
		ServletRequest request = mock(ServletRequest.class);

		assertSame(request, passedOn(filterWithPaths("/app1"), request));
	}

	@Test
	public void shouldWrapHttpRequestsWhenPathsAreConfigured() throws Exception
	{
		HttpServletRequest request = request("/app1/page");

		ServletRequest passedOn = passedOn(filterWithPaths("/app1"), request);

		assertNotSame(request, passedOn);
		assertInstanceOf(HttpServletRequestWrapper.class, passedOn);
	}

	@Test
	public void shouldMatchTrimmedPathsByPrefix() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1: /app2 :");

		assertTrue(filter.isSeparateRequest("/app1/page"));
		assertTrue(filter.isSeparateRequest("/app1"));
		assertTrue(filter.isSeparateRequest("/app2/other"));
		assertFalse(filter.isSeparateRequest("/other"));
		assertFalse(filter.isSeparateRequest("/app"));
		assertFalse(new SeparateSessionFilter().isSeparateRequest("/app1"));
	}

	@Test
	public void shouldAllowDestroy()
	{
		new SeparateSessionFilter().destroy();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// getting the session

	@Test
	public void shouldReturnNoSessionWhenThereIsNoneAndNoneMayBeCreated() throws Exception
	{
		HttpServletRequest withoutSession = mock(HttpServletRequest.class); // getSession(...) answers null
		HttpServletRequest wrapped = (HttpServletRequest)passedOn(filterWithPaths("/app1"), withoutSession);

		assertNull(wrapped.getSession(false));
		assertNull(wrapped.getSession(true));
		assertNull(wrapped.getSession());
	}

	@Test
	public void shouldGiveAWrapperAroundTheSessionOfTheContainer() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");

		HttpSession session = sessionFor(filter, "/app1/page");

		assertNotNull(session);
		assertNotSame(original, session);
		assertNotNull(attributes.get(DATA_ATTRIBUTE)); // the filter keeps its bookkeeping in the session
	}

	@Test
	public void shouldDelegateReadOnlyCallsToTheSessionOfTheContainer() throws Exception
	{
		ServletContext context = mock(ServletContext.class);
		Enumeration<String> names = Collections.enumeration(List.of("x"));
		when(original.getId()).thenReturn("abc");
		when(original.getCreationTime()).thenReturn(Long.valueOf(11));
		when(original.getLastAccessedTime()).thenReturn(Long.valueOf(22));
		when(original.getServletContext()).thenReturn(context);
		when(original.isNew()).thenReturn(Boolean.TRUE);
		when(original.getAttributeNames()).thenReturn(names);
		attributes.put("x", "value");
		HttpSession session = sessionFor(filterWithPaths("/app1"), "/app1/page");

		assertEquals("abc", session.getId());
		assertEquals(11, session.getCreationTime());
		assertEquals(22, session.getLastAccessedTime());
		assertSame(context, session.getServletContext());
		assertTrue(session.isNew());
		assertEquals(1800, session.getMaxInactiveInterval());
		assertEquals("value", session.getAttribute("x"));
		assertSame(names, session.getAttributeNames());
	}

	@Test
	public void shouldSetAndRemoveAttributesOnTheSessionOfTheContainer() throws Exception
	{
		HttpSession session = sessionFor(filterWithPaths("/app1"), "/app1/page");

		session.setAttribute("a", "1");
		assertEquals("1", attributes.get("a"));

		session.removeAttribute("a");
		assertNull(attributes.get("a"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// the request path that decides if a request is a separate one (SVY-22001): the decoded and normalized path of the container, not the raw uri

	private static boolean isSeparate(SeparateSessionFilter filter, HttpServletRequest request)
	{
		return filter.isSeparateRequest(SeparateSessionFilter.getRequestPath(request));
	}

	@Test
	public void shouldClassifyCleanRequestPathsByTheConfiguredPaths() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/separate/");

		assertTrue(isSeparate(filter, request("/ctx/separate/foo", "/separate", "/foo")));
		assertFalse(isSeparate(filter, request("/ctx/other/foo", "/other", "/foo")));
	}

	@Test
	public void shouldClassifyRequestsWithPathParametersDoubleSlashesOrEncodedSegmentsLikeTheCleanPath() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/separate/");

		// the raw uri differs, the container resolves all of them to servlet path /separate and path info /foo
		assertTrue(isSeparate(filter, request("/ctx/;x/separate/foo", "/separate", "/foo")), "path parameter");
		assertTrue(isSeparate(filter, request("/ctx//separate/foo", "/separate", "/foo")), "double slash");
		assertTrue(isSeparate(filter, request("/ctx/%73eparate/foo", "/separate", "/foo")), "encoded segment");
	}

	@Test
	public void shouldBuildTheRequestPathWhenServletPathOrPathInfoIsNull()
	{
		assertEquals("/separate/", SeparateSessionFilter.getRequestPath(request("/ctx/separate/", "/separate/", null)));
		assertEquals("", SeparateSessionFilter.getRequestPath(request("/ctx", null, null)));
		assertEquals("/foo", SeparateSessionFilter.getRequestPath(request("/ctx/foo", null, "/foo")));
	}

	@Test
	public void shouldNotMatchNamesThatOnlyShareThePrefixWithAConfiguredPath() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/separate/");

		assertFalse(isSeparate(filter, request("/ctx/separatefoo/x", "/separatefoo", "/x")), "/separatefoo is not under /separate/");
		assertFalse(isSeparate(filter, request("/ctx/separate", "/separate", null)), "/separate without trailing slash is not under /separate/");
	}

	@Test
	public void shouldHandOutTheSeparateSessionForARequestWhoseRawUriDoesNotStartWithTheSeparatePath() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/separate/");
		HttpServletRequest odd = request("/ctx/;x/separate/foo", "/separate", "/foo");
		HttpSession separate = ((HttpServletRequest)passedOn(filter, odd)).getSession();
		HttpSession other = sessionFor(filter, "/other");

		// when the odd request was classified as non separate, both sessions would belong to the same application and the first invalidate would
		// reach the session of the container
		separate.invalidate();
		verify(original, never()).invalidate();

		other.invalidate();
		verify(original).invalidate();
		verify(odd, never()).getRequestURI(); // the decision does not use the raw uri
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// invalidating

	@Test
	public void shouldInvalidateSessionOfContainerWhenTheOnlyApplicationInvalidates() throws Exception
	{
		HttpSession separate = sessionFor(filterWithPaths("/app1"), "/app1/page");

		separate.invalidate();

		verify(original).invalidate();
	}

	@Test
	public void shouldOnlyRemoveOwnAttributesWhenTheOtherApplicationStillUsesTheSession() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");
		HttpSession separate = sessionFor(filter, "/app1/page");
		HttpSession other = sessionFor(filter, "/other");
		separate.setAttribute("sep", "1");
		other.setAttribute("non", "2");

		separate.invalidate();

		assertNull(attributes.get("sep"));
		assertEquals("2", attributes.get("non"));
		verify(original, never()).invalidate();
	}

	@Test
	public void shouldInvalidateSessionOfContainerWhenTheLastOfBothApplicationsInvalidates() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");
		HttpSession separate = sessionFor(filter, "/app1/page");
		HttpSession other = sessionFor(filter, "/other");

		other.invalidate();
		verify(original, never()).invalidate();
		separate.invalidate();

		verify(original).invalidate();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// timeouts

	@Test
	public void shouldUseLongestTimeoutOfBothApplicationsAndNeverExpireWhenOneDoesNotExpire() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");
		HttpSession separate = sessionFor(filter, "/app1/page");
		HttpSession other = sessionFor(filter, "/other");

		separate.setMaxInactiveInterval(100);
		assertEquals(100, originalInterval.get());

		other.setMaxInactiveInterval(200);
		assertEquals(200, originalInterval.get()); // the application that needs the session longest wins

		separate.setMaxInactiveInterval(0); // 0 or negative means never expire
		assertEquals(0, originalInterval.get());
	}

	@Test
	public void shouldUseOwnTimeoutWhenTheOtherApplicationSetsNone() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");

		sessionFor(filter, "/other").setMaxInactiveInterval(300);

		assertEquals(300, originalInterval.get());
	}

	@Test
	public void shouldRestoreTimeoutOfTheOtherApplicationWhenOneInvalidates() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");
		HttpSession separate = sessionFor(filter, "/app1/page");
		HttpSession other = sessionFor(filter, "/other");
		separate.setMaxInactiveInterval(0);
		other.setMaxInactiveInterval(200);
		assertEquals(0, originalInterval.get());

		separate.invalidate();

		assertEquals(200, originalInterval.get());
	}

	@Test
	public void shouldPutDefaultTimeoutBackWhenTheSessionWillPassivate() throws Exception
	{
		SeparateSessionFilter filter = filterWithPaths("/app1");
		HttpSession separate = sessionFor(filter, "/app1/page");
		HttpSessionActivationListener data = (HttpSessionActivationListener)attributes.get(DATA_ATTRIBUTE);

		data.sessionWillPassivate(new HttpSessionEvent(original));
		assertEquals(1800, originalInterval.get()); // no timeout was changed by anyone yet: nothing to put back

		separate.setMaxInactiveInterval(100);
		assertEquals(100, originalInterval.get());

		data.sessionWillPassivate(new HttpSessionEvent(original));

		assertEquals(1800, originalInterval.get()); // otherwise the passivated session would never be cleaned up
	}
}
