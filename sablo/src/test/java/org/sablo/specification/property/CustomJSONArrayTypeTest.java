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

package org.sablo.specification.property;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sablo.IWebObjectContext;
import org.sablo.specification.PropertyDescription;
import org.sablo.specification.PropertyDescriptionBuilder;
import org.sablo.specification.WebObjectSpecification.PushToServerEnum;
import org.sablo.specification.property.types.StringPropertyType;

/**
 * Unit tests for {@link CustomJSONArrayType#fromJSON} granular updates coming from the browser, in particular malformed indexes.
 */
@SuppressWarnings("nls")
public class CustomJSONArrayTypeTest
{
	private CustomJSONArrayType<String, String> type;
	private ChangeAwareList<String, String> list;
	private BrowserConverterContext context;

	@BeforeEach
	public void setUp()
	{
		type = new CustomJSONArrayType<>(new PropertyDescriptionBuilder().withType(StringPropertyType.INSTANCE).build());
		list = new ChangeAwareList<>(new ArrayList<>(List.of("a", "b")), 1);
		context = new BrowserConverterContext(mock(IWebObjectContext.class), PushToServerEnum.allow);
	}

	private ChangeAwareList<String, String> update(String rowsJSON)
	{
		JSONObject json = new JSONObject("{\"vEr\":1,\"u\":" + rowsJSON + "}");
		return type.fromJSON(json, list, (PropertyDescription)null, context, null);
	}

	@Test
	public void shouldApplyValidIndex()
	{
		assertSame(list, update("[{\"i\":1,\"v\":\"x\"}]"));

		assertEquals(List.of("a", "x"), list.getBaseList());
	}

	@ParameterizedTest
	@ValueSource(strings = { "-1", "2", "100" })
	public void shouldSkipOutOfRangeIndexWithoutThrowing(String index)
	{
		ChangeAwareList<String, String> result = assertDoesNotThrow(() -> update("[{\"i\":" + index + ",\"v\":\"x\"}]"));

		assertSame(list, result);
		assertEquals(List.of("a", "b"), list.getBaseList());
	}

	@Test
	public void shouldStillApplyValidRowsNextToBadOnes()
	{
		update("[{\"i\":-1,\"v\":\"bad\"},{\"i\":0,\"v\":\"z\"},{\"i\":5,\"v\":\"bad\"}]");

		assertEquals(List.of("z", "b"), list.getBaseList());
	}
}
