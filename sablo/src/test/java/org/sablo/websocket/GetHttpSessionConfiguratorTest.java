/*
 * Copyright (C) 2019 Servoy BV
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.sablo.websocket.GetHttpSessionConfigurator.DISABLE_ORIGIN_CHECK;
import static org.sablo.websocket.GetHttpSessionConfigurator.USE_HOST_HEADER;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sablo.filter.SecurityFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * @author rgansevles
 *
 */
@ExtendWith(MockitoExtension.class)
public class GetHttpSessionConfiguratorTest
{
	@Mock
	private HttpServletRequest requestMock;

	@Mock
	private HttpServletResponse responseMock;

	@Mock
	private FilterChain chainMock;

	private final GetHttpSessionConfigurator getHttpSessionConfigurator = new GetHttpSessionConfigurator();

	@BeforeEach
	public void resetToDefault() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(null); // default
	}

	@AfterEach
	public void cleanup() throws Exception
	{
		resetToDefault();
	}

	@Test
	public void checkDisabled() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(DISABLE_ORIGIN_CHECK);

		boolean result = getHttpSessionConfigurator.checkOrigin("http://evil.com");

		assertTrue(result);
	}

	@Test
	public void noOriginHeader() throws Exception
	{
		assertThrows(IllegalArgumentException.class, () -> {
			getHttpSessionConfigurator.checkOrigin(null);
		});
	}

	@Test
	public void nullOriginHeader() throws Exception
	{
		assertThrows(IllegalArgumentException.class, () -> {
			getHttpSessionConfigurator.checkOrigin("null");
		});
	}

	@Test
	public void cannotParseOriginHeader() throws Exception
	{
		boolean result = getHttpSessionConfigurator.checkOrigin("what:is:this");

		assertFalse(result);
	}

	@Test
	public void checkWhitelistRejected() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck("crm.servoy.com, test.servoy.com");

		boolean result = getHttpSessionConfigurator.checkOrigin("http://evil.com");

		assertFalse(result);
	}

	@Test
	public void checkWhitelistAccepted() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck("crm.servoy.com, test.servoy.com");

		boolean result = getHttpSessionConfigurator.checkOrigin("http://test.servoy.com");

		assertTrue(result);
	}

	@Test
	public void checkAgainHostHeaderNoHostHeader() throws Exception
	{
		assertThrows(IllegalArgumentException.class, () -> {
			GetHttpSessionConfigurator.setOriginCheck(USE_HOST_HEADER);

			getHttpSessionConfigurator.checkOrigin("http://test.servoy.com");
		});
	}

	@Test
	public void checkAgainHostHeaderAccepted() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(USE_HOST_HEADER);

		boolean result = checkOrigin("test.servoy.com:8080", "http://test.servoy.com");

		assertTrue(result);
	}

	@Test
	public void checkAgainHostHeaderDefaultAccepted() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(null);

		boolean result = checkOrigin("test.servoy.com:8080", "http://test.servoy.com");

		assertTrue(result);
	}

	@Test
	public void checkAgainHostHeaderAcceptedWithDifferentPort() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(USE_HOST_HEADER);

		boolean result = checkOrigin("test.servoy.com:8080", "http://test.servoy.com:8888");

		assertTrue(result);
	}

	@Test
	public void checkAgainHostHeaderRejected() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(USE_HOST_HEADER);

		boolean result = checkOrigin("test.servoy.com:8080", "http://evil.com");

		assertFalse(result);
	}

	@Test
	public void checkAgainHostHeaderDefaultRejected() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck(null);

		boolean result = checkOrigin("test.servoy.com:8080", "http://evil.com");

		assertFalse(result);
	}

	private boolean checkOrigin(String host, String origin) throws IOException, ServletException
	{
		AtomicBoolean result = new AtomicBoolean();

		when(requestMock.getHeader("Host")).thenReturn(host);
		doAnswer(invocation -> {
			result.set(getHttpSessionConfigurator.checkOrigin(origin));
			return null;
		}).when(chainMock).doFilter(any(), any());

		new SecurityFilter().doFilter(requestMock, responseMock, chainMock);

		verify(chainMock).doFilter(any(), any());

		return result.get();
	}

	// SVY-21998: the Origin header is client supplied and must not be able to forge log lines

	private static final String CONFIGURATOR_LOGGER = GetHttpSessionConfigurator.class.getCanonicalName();

	@Test
	public void unparsableOriginWithLineBreaksIsRejectedAndLoggedOnOneLine() throws Exception
	{
		try (LogCapture capture = new LogCapture(CONFIGURATOR_LOGGER))
		{
			boolean result = getHttpSessionConfigurator.checkOrigin("what:is\r\nFORGED 2026 ERROR:this");

			assertFalse(result);
			assertEquals(1, capture.messages().size());
			assertEquals("checkOrigin: Cannot parse origin header 'what:is\\r\\nFORGED 2026 ERROR:this'", capture.messages().get(0));
			assertFalse(capture.messages().get(0).contains("\r") || capture.messages().get(0).contains("\n"));
		}
	}

	@Test
	public void unparsableOriginIsCappedInTheLog() throws Exception
	{
		try (LogCapture capture = new LogCapture(CONFIGURATOR_LOGGER))
		{
			boolean result = getHttpSessionConfigurator.checkOrigin("a:b" + "x".repeat(500));

			assertFalse(result);
			assertEquals(1, capture.messages().size());
			assertTrue(capture.messages().get(0).contains("...(truncated, 503 chars total)"));
			assertFalse(capture.messages().get(0).contains("x".repeat(400)));
		}
	}

	@Test
	public void rejectedOriginHostWithLineBreaksIsLoggedOnOneLine() throws Exception
	{
		GetHttpSessionConfigurator.setOriginCheck("crm.servoy.com");

		try (LogCapture capture = new LogCapture(CONFIGURATOR_LOGGER))
		{
			boolean result = getHttpSessionConfigurator.checkOrigin("http://evil\r\nFORGED");

			assertFalse(result);
			assertEquals(1, capture.messages().size());
			assertTrue(capture.messages().get(0).contains("originHost 'evil\\r\\nFORGED'"));
			assertFalse(capture.messages().get(0).contains("\r") || capture.messages().get(0).contains("\n"));
		}
	}
}
