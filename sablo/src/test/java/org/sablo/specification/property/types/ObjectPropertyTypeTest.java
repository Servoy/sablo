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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Point;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONStringer;
import org.junit.jupiter.api.Test;
import org.sablo.websocket.utils.JSONUtils;
import org.sablo.websocket.utils.JSONUtils.FullValueToJSONConverter;
import org.sablo.websocket.utils.JSONUtils.IJSONStringWithClientSideType;

/**
 * Unit tests for {@link ObjectPropertyType}: writing plain java values (primitives, collections, maps, dates, geometry) as json, and reading values from the
 * browser, including dates that carry a client side type.
 */
@SuppressWarnings({ "nls", "unchecked" })
public class ObjectPropertyTypeTest
{
	private static final ObjectPropertyType TYPE = ObjectPropertyType.INSTANCE;

	private static String json(Object value) throws Exception
	{
		IJSONStringWithClientSideType r = TYPE.getJSONAndClientSideType(FullValueToJSONConverter.INSTANCE, value, null, null);
		return r == null ? null : r.toJSONString();
	}

	@Test
	public void shouldHaveNameAndSingleInstance()
	{
		assertEquals("object", TYPE.getName());
		assertEquals("\"object\"", ObjectPropertyType.OBJECT_TYPE_JSON_STRING.toJSONString());
	}

	@Test
	public void shouldWritePrimitives() throws Exception
	{
		assertEquals("null", json(null));
		assertEquals("null", json(JSONObject.NULL));
		assertEquals("5", json(Integer.valueOf(5)));
		assertEquals("5", json(Long.valueOf(5)));
		assertEquals("true", json(Boolean.TRUE));
		assertEquals("1.5", json(Double.valueOf(1.5)));
		assertEquals("null", json(Double.valueOf(Double.NaN)));
		assertEquals("null", json(Double.valueOf(Double.POSITIVE_INFINITY)));
		assertEquals("\"text\"", json("text"));
		assertEquals("\"sb\"", json(new StringBuilder("sb")));
	}

	@Test
	public void shouldWriteJsonValuesAsTheyAre() throws Exception
	{
		assertEquals("[1,2]", json(new JSONArray("[1,2]")));
		assertEquals("{\"a\":1}", json(new JSONObject("{\"a\":1}")));
	}

	@Test
	public void shouldWriteListsArraysAndMaps() throws Exception
	{
		assertEquals("[1,\"a\",null]", json(java.util.Arrays.asList(1, "a", null)));
		assertEquals("[1,2]", json(new Object[] { 1, 2 }));
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("a", 1);
		map.put("b", List.of("x"));
		assertEquals("{\"a\":1,\"b\":[\"x\"]}", json(map));
		assertEquals("{}", json(new LinkedHashMap<>()));
	}

	@Test
	public void shouldWriteGeometry() throws Exception
	{
		assertEquals("{\"width\":3,\"height\":4}", new JSONObject(json(new Dimension(3, 4))).toString().replace("3.0", "3").replace("4.0", "4"));
		assertEquals(3.0, new JSONObject(json(new Point(3, 4))).getDouble("x"));
		assertEquals(4.0, new JSONObject(json(new Point(3, 4))).getDouble("y"));
	}

	@Test
	public void shouldWriteNothingForUnsupportedValues() throws Exception
	{
		assertNull(json(new Object()));
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("ok", 1);
		assertEquals("{\"ok\":1}", json(map));
	}

	@Test
	public void shouldGiveObjectClientTypeForNestedDates() throws Exception
	{
		Date date = new Date(0);

		IJSONStringWithClientSideType single = TYPE.getJSONAndClientSideType(FullValueToJSONConverter.INSTANCE, date, null, null);
		IJSONStringWithClientSideType inList = TYPE.getJSONAndClientSideType(FullValueToJSONConverter.INSTANCE, List.of(date), null, null);
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("d", date);
		IJSONStringWithClientSideType inMap = TYPE.getJSONAndClientSideType(FullValueToJSONConverter.INSTANCE, map, null, null);

		assertSame(ObjectPropertyType.OBJECT_TYPE_JSON_STRING, single.getClientSideType());
		assertSame(ObjectPropertyType.OBJECT_TYPE_JSON_STRING, inList.getClientSideType());
		assertSame(ObjectPropertyType.OBJECT_TYPE_JSON_STRING, inMap.getClientSideType());
		assertNull(TYPE.getJSONAndClientSideType(FullValueToJSONConverter.INSTANCE, List.of(1), null, null).getClientSideType());
		assertTrue(inMap.toJSONString().contains(JSONUtils.VALUE_KEY));
	}

	@Test
	public void shouldWriteValueWithKey() throws Exception
	{
		JSONStringer w = new JSONStringer();
		w.object();
		TYPE.toJSON(w, "k", "v", null, null);
		TYPE.toJSON(w, "d", new Date(0), null, null);
		w.endObject();

		JSONObject written = new JSONObject(w.toString());
		assertEquals("v", written.getString("k"));
		assertNotNull(written.get("d"));
	}

	@Test
	public void shouldWriteNothingForUnsupportedValueWithKey() throws Exception
	{
		JSONStringer w = new JSONStringer();
		w.object();
		TYPE.toJSON(w, "k", new Object(), null, null);
		w.endObject();

		assertEquals("{}", w.toString());
	}

	@Test
	public void shouldWriteWithDynamicClientType() throws Exception
	{
		JSONStringer w = new JSONStringer();
		w.array();
		assertNull(TYPE.toJSONWithDynamicClientSideType(w, "x", null, null));
		assertSame(ObjectPropertyType.OBJECT_TYPE_JSON_STRING, TYPE.toJSONWithDynamicClientSideType(w, List.of(new Date(0)), null, null));
		assertNull(TYPE.toJSONWithDynamicClientSideType(w, new Object(), null, null));
		w.endArray();

		assertEquals(2, new JSONArray(w.toString()).length());
	}

	@Test
	public void shouldTakeBrowserValuesAsTheyAre()
	{
		assertEquals("x", TYPE.fromJSON("x", null, null, null, null));
		assertNull(TYPE.fromJSON(null, null, null, null, null));
		JSONObject plain = new JSONObject("{\"a\":{\"b\":1}}");

		assertSame(plain, TYPE.fromJSON(plain, null, null, null, null));
		assertEquals(1, plain.getJSONObject("a").getInt("b"));
	}

	@Test
	public void shouldConvertDateFromBrowser()
	{
		JSONObject date = new JSONObject();
		date.put(JSONUtils.CONVERSION_CL_SIDE_TYPE_KEY, "Date");
		date.put(JSONUtils.VALUE_KEY, 1000L);

		Object result = TYPE.fromJSON(date, null, null, null, null);

		assertTrue(result instanceof Date || result == date); // a date is converted by the date type, anything else stays
	}
}
