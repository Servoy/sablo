/*
 * Copyright (C) 2014 Servoy BV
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
package org.sablo.property.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Dimension;
import java.awt.Point;

import org.json.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sablo.specification.property.types.ObjectPropertyType;
import org.sablo.util.TestBaseWebsocketSession;
import org.sablo.websocket.BaseWindow;
import org.sablo.websocket.CurrentWindow;
import org.sablo.websocket.WebsocketSessionKey;
import org.sablo.websocket.utils.JSONUtils;
import org.sablo.websocket.utils.JSONUtils.IJSONStringWithClientSideType;

/**
 * Regression test for SVY-21358: the generic 'object' serializer must handle
 * {@link java.awt.Dimension} and {@link java.awt.Point} gracefully (safety net) instead
 * of hitting the final 'unsupported value type' error branch, while still returning null
 * (firing that branch) for genuinely unknown types.
 *
 * @author sdd
 */
public class ObjectPropertyTypeSerializationTest
{
	@BeforeEach
	public void setUp() throws Exception
	{
		TestBaseWebsocketSession wsSession = new TestBaseWebsocketSession(new WebsocketSessionKey("1", 42));
		CurrentWindow.set(new BaseWindow(wsSession, 11, "Test"));
		Assertions.assertNotNull(CurrentWindow.get(), "no window");
		Assertions.assertNotNull(CurrentWindow.get().getSession(), "no wsSession");
	}

	@Test
	public void testDimensionSerializesWithoutError() throws Exception
	{
		Dimension dim = new Dimension(140, 20);

		IJSONStringWithClientSideType result = ObjectPropertyType.INSTANCE.getJSONAndClientSideType(
			JSONUtils.FullValueToJSONConverter.INSTANCE, dim, null, null);

		assertNotNull(result, "Dimension should be serializable by the object type (safety net)");

		JSONObject json = new JSONObject(result.toJSONString());
		assertEquals(140, json.getDouble("width"), 0);
		assertEquals(20, json.getDouble("height"), 0);
		assertEquals(2, json.length(), "only width/height keys expected");
	}

	@Test
	public void testPointSerializesWithoutError() throws Exception
	{
		Point point = new Point(10, 20);

		IJSONStringWithClientSideType result = ObjectPropertyType.INSTANCE.getJSONAndClientSideType(
			JSONUtils.FullValueToJSONConverter.INSTANCE, point, null, null);

		assertNotNull(result, "Point should be serializable by the object type (safety net)");

		JSONObject json = new JSONObject(result.toJSONString());
		assertEquals(10, json.getDouble("x"), 0);
		assertEquals(20, json.getDouble("y"), 0);
		assertEquals(2, json.length(), "only x/y keys expected");
	}

	@Test
	public void testUnsupportedTypeStillReturnsNull() throws Exception
	{
		Object unsupported = new UnsupportedPojo();

		IJSONStringWithClientSideType result = ObjectPropertyType.INSTANCE.getJSONAndClientSideType(
			JSONUtils.FullValueToJSONConverter.INSTANCE, unsupported, null, null);

		assertNull(result, "genuinely unsupported type must still hit the generic error branch (return null)");
	}

	private static class UnsupportedPojo
	{
		@SuppressWarnings("unused")
		final int someField = 1;
	}
}
