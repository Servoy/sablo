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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.json.JSONException;
import org.junit.jupiter.api.Test;
import org.sablo.specification.Package.IPackageReader;

/**
 * Unit tests for parsing layout specifications in {@link WebLayoutSpecification}.
 */
@SuppressWarnings("nls")
public class WebLayoutSpecificationTest
{
	private final IPackageReader reader = mock(IPackageReader.class);

	@Test
	public void shouldParseMinimalLayoutWithDefaults() throws Exception
	{
		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec("{\"name\":\"row\"}", "pkg", reader);

		assertEquals("row", spec.getName());
		assertEquals("pkg", spec.getPackageName());
		assertFalse(spec.isTopContainer());
		assertFalse(spec.isCSSPosition());
		assertTrue(spec.getAllowedChildren().isEmpty());
		assertTrue(spec.getExcludedChildren().isEmpty());
		assertTrue(spec.getDirectives().isEmpty());
		assertNull(spec.getAttributes());
	}

	@Test
	public void shouldParseAllLayoutSettings() throws Exception
	{
		String json = "{\"name\":\"row\",\"displayName\":\"Row\",\"topContainer\":true,\"layout\":\"css\",\"designStyleClass\":\"design-row\"," + //
			"\"contains\":[\"col\",\"cell\"],\"directives\":[\"svyDirA\",\"svyDirB\"],\"replacement\":\"newrow\"}";

		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec(json, "pkg", reader);

		assertEquals("Row", spec.getDisplayName());
		assertTrue(spec.isTopContainer());
		assertTrue(spec.isCSSPosition());
		assertEquals("design-row", spec.getDesignStyleClass());
		assertEquals(List.of("col", "cell"), spec.getAllowedChildren());
		assertEquals(List.of("svyDirA", "svyDirB"), spec.getDirectives());
		assertEquals("newrow", spec.getReplacement());
	}

	@Test
	public void shouldIgnoreContainsWhenExcludesIsPresent() throws Exception
	{
		String json = "{\"name\":\"row\",\"contains\":[\"col\"],\"excludes\":[\"form\",\"tabpanel\"]}";

		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec(json, "pkg", reader);

		assertTrue(spec.getAllowedChildren().isEmpty());
		assertEquals(List.of("form", "tabpanel"), spec.getExcludedChildren());
	}

	@Test
	public void shouldReturnUnmodifiableLists() throws Exception
	{
		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec("{\"name\":\"row\",\"contains\":[\"col\"]}", "pkg", reader);

		assertThrows(UnsupportedOperationException.class, () -> spec.getAllowedChildren().add("x"));
		assertThrows(UnsupportedOperationException.class, () -> spec.getExcludedChildren().add("x"));
		assertThrows(UnsupportedOperationException.class, () -> spec.getDirectives().add("x"));
	}

	@Test
	public void shouldAddPrivateTagTypePropertyWithDefaultWhenNotInModel() throws Exception
	{
		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec("{\"name\":\"row\",\"tagType\":\"section\"}", "pkg", reader);

		PropertyDescription tagType = spec.getProperty("tagType");
		assertNotNull(tagType);
		assertEquals("section", tagType.getDefaultValue());
		assertTrue(tagType.hasDefault());
	}

	@Test
	public void shouldOverrideDefaultOfTagTypeDeclaredInModel() throws Exception
	{
		String json = "{\"name\":\"row\",\"tagType\":\"section\",\"model\":{\"tagType\":{\"type\":\"string\",\"default\":\"div\"}}}";

		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec(json, "pkg", reader);

		assertEquals("section", spec.getProperty("tagType").getDefaultValue());
	}

	@Test
	public void shouldReadDefinitionAndAttributesFromPackage() throws Exception
	{
		when(reader.readTextFile(eq("row.json"), any())).thenReturn("{\"some\":\"config\"}");
		when(reader.readTextFile(eq("attrs.json"), any())).thenReturn("{\"attributes\":{\"zeta\":\"string\",\"alpha\":\"int\"}}");

		WebLayoutSpecification spec = WebLayoutSpecification.parseLayoutSpec( //
			"{\"name\":\"row\",\"definition\":\"row.json\",\"attributes\":\"attrs.json\"}", "pkg", reader);

		assertEquals("row.json", spec.getDefinition());
		verify(reader).readTextFile(eq("row.json"), any());
		// attributes are kept sorted by name
		assertEquals(List.of("alpha", "zeta"), List.copyOf(spec.getAttributes().keySet()));
	}

	@Test
	public void shouldFailOnLayoutWithoutName()
	{
		assertThrows(JSONException.class, () -> WebLayoutSpecification.parseLayoutSpec("{\"displayName\":\"nameless\"}", "pkg", reader));
	}
}
