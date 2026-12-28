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

package org.sablo.specification.property.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.util.Base64;

import javax.crypto.spec.SecretKeySpec;

import org.json.JSONWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SecureStringPropertyType} (SVY-21998): the error logs must not contain the plain value or the token.
 */
@SuppressWarnings("nls")
public class SecureStringPropertyTypeTest
{
	private LogCapture capture;

	@BeforeEach
	public void setUp()
	{
		capture = new LogCapture(SecureStringPropertyType.class.getCanonicalName());
	}

	@AfterEach
	public void tearDown()
	{
		capture.close();
	}

	private static String encrypt(SecureStringPropertyType type, String value) throws Exception
	{
		StringWriter out = new StringWriter();
		JSONWriter writer = new JSONWriter(out).array();
		type.toJSON(writer, null, value, null, null);
		writer.endArray();
		String json = out.toString(); // [<value>]
		return json.substring(1, json.length() - 1);
	}

	@Test
	public void shouldNotLogPlainValueWhenEncryptingFails() throws Exception
	{
		// a 5 byte AES key is rejected by the cipher, so encrypting fails
		SecureStringPropertyType broken = new SecureStringPropertyType(new SecretKeySpec(new byte[5], "AES"));

		String json = encrypt(broken, "TOP-SECRET-PLAIN-VALUE");

		assertEquals("null", json); // the value is not sent when encrypting failed
		assertEquals(1, capture.messages().size());
		assertEquals("ERROR", capture.levels().get(0));
		assertTrue(capture.messages().get(0).contains("Error encrypting string"));
		assertFalse(capture.messages().get(0).contains("TOP-SECRET-PLAIN-VALUE"));
	}

	@Test
	public void shouldNotLogTokenWhenItIsNoBase64()
	{
		String token = "CLIENT-TOKEN-NOT-BASE64!!";

		assertNull(SecureStringPropertyType.INSTANCE.fromJSON(token, null, null, null, null));

		assertEquals(1, capture.messages().size());
		assertEquals("ERROR", capture.levels().get(0));
		assertTrue(capture.messages().get(0).contains("Error decrypting string (token length " + token.length() + ")"));
		assertFalse(capture.messages().get(0).contains("CLIENT-TOKEN"));
	}

	@Test
	public void shouldNotLogTokenWhenItCannotBeAuthenticated()
	{
		byte[] garbage = new byte[48];
		for (int i = 0; i < garbage.length; i++)
			garbage[i] = (byte)(i * 7 + 3);
		String token = Base64.getEncoder().encodeToString(garbage); // valid base64 but not produced by us: authentication fails

		assertNull(SecureStringPropertyType.INSTANCE.fromJSON(token, null, null, null, null));

		assertEquals(1, capture.messages().size());
		assertFalse(capture.messages().get(0).contains(token));
		assertTrue(capture.messages().get(0).contains("token length " + token.length()));
	}

	@Test
	public void shouldNotLogAnythingForAValidRoundTrip() throws Exception
	{
		String json = encrypt(SecureStringPropertyType.INSTANCE, "value");
		String token = json.substring(1, json.length() - 1); // strip the json quotes of the string value
		assertNotEquals("value", token);

		assertEquals("value", SecureStringPropertyType.INSTANCE.fromJSON(token, null, null, null, null));
		assertTrue(capture.messages().isEmpty());
	}
}
