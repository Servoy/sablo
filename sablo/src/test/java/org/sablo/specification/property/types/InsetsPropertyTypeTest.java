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

import java.awt.Insets;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link InsetsPropertyType#fromJSON}: parsing of the paddings coming from the browser.
 */
@SuppressWarnings("nls")
public class InsetsPropertyTypeTest
{
	private static Insets fromJSON(Object json, Insets previous)
	{
		return InsetsPropertyType.INSTANCE.fromJSON(json, previous, null, null, null);
	}

	@Test
	public void shouldMapAllFourSides()
	{
		Insets insets = fromJSON(new JSONObject("{\"paddingTop\":\"1px\",\"paddingLeft\":\"2px\",\"paddingBottom\":\"3px\",\"paddingRight\":\"4px\"}"), null);

		assertEquals(new Insets(1, 2, 3, 4), insets);
	}

	@Test
	public void shouldUseZeroForMissingKeysEvenWithPreviousValue()
	{
		assertEquals(new Insets(0, 0, 0, 0), fromJSON(new JSONObject("{}"), new Insets(1, 2, 3, 4)));
		assertEquals(new Insets(7, 0, 0, 0), fromJSON(new JSONObject("{\"paddingTop\":\"7px\"}"), null));
	}

	@Test
	public void shouldAcceptNumberWithAndWithoutPx()
	{
		assertEquals(5, fromJSON(new JSONObject("{\"paddingTop\":\"5\"}"), null).top);
		assertEquals(5, fromJSON(new JSONObject("{\"paddingTop\":\"5px\"}"), null).top);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "x", "px", "5em" })
	public void shouldKeepPreviousSideForInvalidValue(String bad)
	{
		Insets insets = fromJSON(new JSONObject().put("paddingTop", bad).put("paddingLeft", bad).put("paddingBottom", bad).put("paddingRight", bad),
			new Insets(1, 2, 3, 4));

		assertEquals(new Insets(1, 2, 3, 4), insets);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "x", "px" })
	public void shouldUseZeroForInvalidValueWithoutPreviousValue(String bad)
	{
		assertEquals(new Insets(0, 0, 0, 0), fromJSON(new JSONObject().put("paddingTop", bad).put("paddingRight", bad), null));
	}

	@Test
	public void shouldStillParseOtherSidesWhenOneIsBad()
	{
		Insets insets = fromJSON(new JSONObject("{\"paddingTop\":\"x\",\"paddingLeft\":\"6px\",\"paddingBottom\":\"7px\",\"paddingRight\":\"8px\"}"),
			new Insets(1, 2, 3, 4));

		assertEquals(new Insets(1, 6, 7, 8), insets);
	}

	@Test
	public void shouldGiveEmptyInsetsForNonJSONObject()
	{
		assertEquals(new Insets(0, 0, 0, 0), fromJSON("nothing", new Insets(1, 2, 3, 4)));
		assertEquals(new Insets(0, 0, 0, 0), fromJSON(null, null));
	}
}
