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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link FontPropertyType#fromJSON}: parsing of the font size coming from the browser.
 */
@SuppressWarnings("nls")
public class FontPropertyTypeTest
{
	private static Font fromJSON(Object json, Font previous)
	{
		return FontPropertyType.INSTANCE.fromJSON(json, previous, null, null, null);
	}

	@Test
	public void shouldParseSizeWithPxSuffix()
	{
		assertEquals(14, fromJSON(new JSONObject("{\"fontSize\":\"14px\"}"), null).getSize());
	}

	@Test
	public void shouldParseSizeWithoutSuffix()
	{
		assertEquals(14, fromJSON(new JSONObject("{\"fontSize\":\"14\"}"), null).getSize());
	}

	@Test
	public void shouldUseDefaultSizeWhenFontSizeIsMissingAndThereIsNoPreviousFont()
	{
		assertEquals(12, fromJSON(new JSONObject("{\"fontFamily\":\"Arial\"}"), null).getSize());
	}

	@Test
	public void shouldKeepPreviousSizeWhenFontSizeIsMissing()
	{
		assertEquals(20, fromJSON(new JSONObject("{}"), new Font("Arial", Font.PLAIN, 20)).getSize());
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "", "px", "1.5em" })
	public void shouldFallBackToDefaultSizeForInvalidFontSize(String badSize)
	{
		assertEquals(12, fromJSON(new JSONObject().put("fontSize", badSize), null).getSize());
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "", "px" })
	public void shouldFallBackToPreviousSizeForInvalidFontSize(String badSize)
	{
		assertEquals(20, fromJSON(new JSONObject().put("fontSize", badSize), new Font("Arial", Font.PLAIN, 20)).getSize());
	}

	@Test
	public void shouldStillApplyStyleWhenSizeIsInvalid()
	{
		Font font = fromJSON(new JSONObject("{\"fontSize\":\"abc\",\"fontWeight\":\"bold\",\"fontStyle\":\"italic\"}"), null);

		assertEquals(12, font.getSize());
		assertTrue(font.isBold());
		assertTrue(font.isItalic());
	}
}
