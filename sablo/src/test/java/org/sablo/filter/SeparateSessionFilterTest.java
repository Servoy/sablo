package org.sablo.filter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

public class SeparateSessionFilterTest
{
	private SeparateSessionFilter filter;

	@Before
	public void setUp() throws Exception
	{
		filter = new SeparateSessionFilter();
		FilterConfig config = mock(FilterConfig.class);
		when(config.getInitParameter("paths")).thenReturn("/separate/");
		filter.init(config);
	}

	private HttpServletRequest request(String requestUri, String servletPath, String pathInfo)
	{
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRequestURI()).thenReturn(requestUri);
		when(request.getContextPath()).thenReturn("/ctx");
		when(request.getServletPath()).thenReturn(servletPath);
		when(request.getPathInfo()).thenReturn(pathInfo);
		return request;
	}

	private boolean isSeparate(String uri, String servletPath, String pathInfo)
	{
		return filter.isSeparateRequest(SeparateSessionFilter.getRequestPath(request(uri, servletPath, pathInfo)));
	}

	@Test
	public void plainMatch()
	{
		assertTrue(isSeparate("/ctx/separate/foo", "/separate", "/foo"));
	}

	@Test
	public void plainNoMatch()
	{
		assertFalse(isSeparate("/ctx/other/foo", "/other", "/foo"));
	}

	@Test
	public void pathParameterMatch()
	{
		assertTrue(isSeparate("/ctx/;x/separate/foo", "/separate", "/foo"));
	}

	@Test
	public void doubleSlashMatch()
	{
		assertTrue(isSeparate("/ctx//separate/foo", "/separate", "/foo"));
	}

	@Test
	public void encodedSegmentMatch()
	{
		assertTrue(isSeparate("/ctx/%73eparate/foo", "/separate", "/foo"));
	}

	@Test
	public void nullPathInfo()
	{
		assertEquals("/separate/", SeparateSessionFilter.getRequestPath(request("/ctx/separate/", "/separate/", null)));
		assertEquals("", SeparateSessionFilter.getRequestPath(request("/ctx", null, null)));
		assertTrue(isSeparate("/ctx/separate/", "/separate/", null));
	}

	@Test
	public void longerNameSharingPrefixWithoutSlashDoesNotMatch()
	{
		assertFalse("/separatefoo must not match configured path /separate/", isSeparate("/ctx/separatefoo/x", "/separatefoo", "/x"));
	}

	@Test
	public void servletPathOnlyWithoutTrailingSlashDoesNotMatch()
	{
		assertFalse("/separate (no trailing slash) is not under /separate/", isSeparate("/ctx/separate", "/separate", null));
	}

	@Test
	public void multiplePathsAnyMatches() throws Exception
	{
		SeparateSessionFilter multi = new SeparateSessionFilter();
		FilterConfig config = mock(FilterConfig.class);
		when(config.getInitParameter("paths")).thenReturn(" /rfb/ : /websocket/ ::");
		multi.init(config);

		assertTrue(multi.isSeparateRequest("/rfb/x"));
		assertTrue(multi.isSeparateRequest("/websocket/x"));
		assertFalse(multi.isSeparateRequest("/other/x"));
	}

	@Test
	public void noPathsConfiguredNothingIsSeparate() throws Exception
	{
		SeparateSessionFilter unconfigured = new SeparateSessionFilter();
		FilterConfig config = mock(FilterConfig.class);
		unconfigured.init(config); // getInitParameter returns null
		assertFalse(unconfigured.isSeparateRequest("/separate/foo"));
	}

	@Test
	public void noPathsConfiguredRequestIsNotWrapped() throws Exception
	{
		SeparateSessionFilter unconfigured = new SeparateSessionFilter();
		HttpServletRequest req = request("/ctx/separate/foo", "/separate", "/foo");
		ServletResponse resp = mock(ServletResponse.class);
		FilterChain chain = mock(FilterChain.class);

		unconfigured.doFilter(req, resp, chain);

		verify(chain).doFilter(same(req), same(resp));
	}

	/**
	 * Calls getSession() on the request wrapper the filter hands to the chain, with a shared underlying http session.
	 * Returns the separate session wrapper handed out.
	 */
	private HttpSession wrappedSession(HttpServletRequest raw, HttpSession underlying) throws Exception
	{
		when(raw.getSession(true)).thenReturn(underlying);
		FilterChain chain = mock(FilterChain.class);
		filter.doFilter(raw, mock(ServletResponse.class), chain);
		ArgumentCaptor<ServletRequest> captor = ArgumentCaptor.forClass(ServletRequest.class);
		verify(chain).doFilter(captor.capture(), any(ServletResponse.class));
		return ((HttpServletRequest)captor.getValue()).getSession();
	}

	private HttpSession underlyingSession()
	{
		HttpSession underlying = mock(HttpSession.class);
		Map<String, Object> attributes = new HashMap<>();
		when(underlying.getAttribute(anyString())).thenAnswer(inv -> attributes.get(inv.getArgument(0)));
		doAnswer(inv -> attributes.put(inv.getArgument(0), inv.getArgument(1))).when(underlying).setAttribute(anyString(), any());
		return underlying;
	}

	@Test
	public void getSessionClassifiesOddRawUriAsSeparateAndIgnoresRequestUri() throws Exception
	{
		HttpSession underlying = underlyingSession();
		// raw URI would not start with /separate/ after the context path, container values do
		HttpServletRequest separateRaw = request("/ctx/;x/separate/foo", "/separate", "/foo");
		HttpServletRequest otherRaw = request("/ctx/other/foo", "/other", "/foo");

		HttpSession separateSession = wrappedSession(separateRaw, underlying);
		HttpSession otherSession = wrappedSession(otherRaw, underlying);

		// invalidating the separate one must keep the underlying session alive since the non-separate one is still present
		separateSession.invalidate();
		verify(underlying, never()).invalidate();

		otherSession.invalidate();
		verify(underlying).invalidate();

		verify(separateRaw, never()).getRequestURI();
	}
}
