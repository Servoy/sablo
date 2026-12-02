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

package org.sablo.specification;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ValuesConfig}, the configuration of the 'values' property type.
 */
@SuppressWarnings("nls")
public class ValuesConfigTest
{
	@Test
	public void shouldHaveEmptyDefaults()
	{
		ValuesConfig config = new ValuesConfig();

		assertFalse(config.hasDefault());
		assertNull(config.getRealDefault());
		assertNull(config.getDisplayDefault());
		assertNull(config.getReal());
		assertNull(config.getDisplay());
		assertFalse(config.isEditable());
		assertFalse(config.isMultiple());
		assertEquals(-1, config.getRealIndexOf("x"));
		assertEquals(-1, config.getRealIndexOf(null));
	}

	@Test
	public void shouldKeepDefaultValue()
	{
		ValuesConfig config = new ValuesConfig();

		assertSame(config, config.addDefault(Integer.valueOf(0), "none"));

		assertTrue(config.hasDefault());
		assertEquals(Integer.valueOf(0), config.getRealDefault());
		assertEquals("none", config.getDisplayDefault());
	}

	@Test
	public void shouldKeepRealAndDisplayValues()
	{
		ValuesConfig config = new ValuesConfig();
		Object[] real = { Integer.valueOf(1), Integer.valueOf(2) };
		String[] display = { "one", "two" };

		assertSame(config, config.setValues(real, display));

		assertSame(real, config.getReal());
		assertSame(display, config.getDisplay());
	}

	@Test
	public void shouldUseStringValuesAsDisplayValuesToo()
	{
		ValuesConfig config = new ValuesConfig();
		String[] values = { "a", "b" };

		assertSame(config, config.setValues(values));

		assertSame(values, config.getReal());
		assertSame(values, config.getDisplay());
	}

	@Test
	public void shouldTurnOtherValuesIntoDisplayTexts()
	{
		ValuesConfig config = new ValuesConfig();
		Object[] values = { Integer.valueOf(1), null, Boolean.TRUE };

		config.setValues(values);

		assertSame(values, config.getReal());
		assertArrayEquals(new String[] { "1", "", "true" }, config.getDisplay()); // a null becomes an empty text
	}

	@Test
	public void shouldFindIndexOfRealValue()
	{
		ValuesConfig config = new ValuesConfig().setValues(new Object[] { "a", null, Integer.valueOf(3) });

		assertEquals(0, config.getRealIndexOf("a"));
		assertEquals(1, config.getRealIndexOf(null));
		assertEquals(2, config.getRealIndexOf(Integer.valueOf(3)));
		assertEquals(-1, config.getRealIndexOf("missing"));
		assertEquals(-1, config.getRealIndexOf(Long.valueOf(3))); // equal number, but another type
	}

	@Test
	public void shouldShiftIndexByOneWhenThereIsADefaultEntry()
	{
		ValuesConfig config = new ValuesConfig().setValues(new Object[] { "a", "b" }).addDefault("x", "default");

		assertEquals(1, config.getRealIndexOf("a"));
		assertEquals(2, config.getRealIndexOf("b"));
		assertEquals(-1, config.getRealIndexOf("x")); // the default value itself is not one of the real values
	}

	@Test
	public void shouldKeepEditableAndMultiple()
	{
		ValuesConfig config = new ValuesConfig();

		assertSame(config, config.setEditable(true));
		assertSame(config, config.setMultiple(true));

		assertTrue(config.isEditable());
		assertTrue(config.isMultiple());

		config.setEditable(false).setMultiple(false);

		assertFalse(config.isEditable());
		assertFalse(config.isMultiple());
	}
}
