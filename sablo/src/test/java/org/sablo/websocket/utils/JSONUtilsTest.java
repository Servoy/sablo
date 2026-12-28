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

package org.sablo.websocket.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link JSONUtils#areJSONEqual(Object, Object, String)}.
 */
@SuppressWarnings("nls")
public class JSONUtilsTest
{

	@Test
	public void shouldBeEqualOnlyForTwoNulls()
	{
		assertTrue(JSONUtils.areJSONEqual(null, null));
	}

	@Test
	public void shouldNotBeEqualWhenOnlyTheFirstIsNull()
	{
		assertFalse(JSONUtils.areJSONEqual(null, "x"));
		assertFalse(JSONUtils.areJSONEqual(null, new JSONObject("{\"a\":1}")));
		assertFalse(JSONUtils.areJSONEqual(null, new JSONArray("[1]")));
	}

	@Test
	public void shouldNotBeEqualWhenOnlyTheSecondIsNull()
	{
		assertFalse(JSONUtils.areJSONEqual("x", null));
		assertFalse(JSONUtils.areJSONEqual(new JSONObject("{\"a\":1}"), null));
	}

	@Test
	public void shouldCompareObjectsIgnoringKeyOrder()
	{
		assertTrue(JSONUtils.areJSONEqual(new JSONObject("{\"a\":1,\"b\":[1,2,{\"c\":\"d\"}]}"), new JSONObject("{\"b\":[1,2,{\"c\":\"d\"}],\"a\":1}")));
	}

	@Test
	public void shouldDetectDifferentNestedValuesAndArrayOrder()
	{
		assertFalse(JSONUtils.areJSONEqual(new JSONObject("{\"a\":{\"b\":1}}"), new JSONObject("{\"a\":{\"b\":2}}")));
		assertFalse(JSONUtils.areJSONEqual(new JSONArray("[1,2]"), new JSONArray("[2,1]")));
		assertFalse(JSONUtils.areJSONEqual(new JSONObject("{\"a\":1}"), new JSONObject("{\"a\":1,\"b\":2}")));
	}

	@Test
	public void shouldIgnoreKeysMatchingTheRegex()
	{
		JSONObject first = new JSONObject("{\"a\":1,\"skip\":5,\"n\":{\"skipMe\":1,\"x\":2}}");
		JSONObject second = new JSONObject("{\"a\":1,\"skip\":6,\"n\":{\"skipMe\":9,\"x\":2}}");

		assertFalse(JSONUtils.areJSONEqual(first, second));
		assertTrue(JSONUtils.areJSONEqual(first, second, "skip.*"));
	}

	@Test
	public void shouldCompareJSONPrimitivesByEquals()
	{
		assertTrue(JSONUtils.areJSONEqual("x", "x"));
		assertFalse(JSONUtils.areJSONEqual("x", "y"));
	}
}
