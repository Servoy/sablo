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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.websocket.utils.JSONUtils.EmbeddableJSONWriter;
import org.skyscreamer.jsonassert.JSONAssert;

/**
 * Unit tests for {@link ClientSideTypeCache}: which client side type information is written for a web object specification, and the caching.
 */
@SuppressWarnings("nls")
public class ClientSideTypeCacheTest
{

	private static WebObjectSpecification parse(String json)
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		return WebObjectSpecification.parseSpec(json, "pkg", reader, null);
	}

	private static void assertClientSideJSON(String expected, EmbeddableJSONWriter actual) throws Exception
	{
		assertNotNull(actual, "something should have been written");
		JSONAssert.assertEquals(expected, actual.toJSONString(), true);
	}

	@Test
	public void shouldWriteNothingWhenNoPropertyNeedsClientSideInfo() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"plain\",\"definition\":\"plain.js\",\"model\":{\"text\":\"string\",\"count\":\"int\"}}");

		assertNull(ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWriteClientSideTypeOfConvertingProperty() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{\"when\":\"date\",\"text\":\"string\"}}");

		assertClientSideJSON("{\"p\":{\"when\":\"Date\"}}", ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWritePushToServerOrdinalForEachDeclaredValue() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{" + //
			"\"r\":{\"type\":\"string\",\"pushToServer\":\"reject\"}," + //
			"\"a\":{\"type\":\"int\",\"pushToServer\":\"allow\"}," + //
			"\"s\":{\"type\":\"string\",\"pushToServer\":\"shallow\"}," + //
			"\"d\":{\"type\":\"string\",\"pushToServer\":\"deep\"}}}");

		assertClientSideJSON("{\"p\":{\"r\":{\"s\":0},\"a\":{\"s\":1},\"s\":{\"s\":2},\"d\":{\"s\":3}}}", ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWriteTypeAndPushToServerTogether() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{\"when\":{\"type\":\"date\",\"pushToServer\":\"allow\"}}}");

		assertClientSideJSON("{\"p\":{\"when\":{\"t\":\"Date\",\"s\":1}}}", ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWriteCustomObjectTypesAndReferenceThemFromProperties() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{\"item\":\"ct\"}," + //
			"\"types\":{\"ct\":{\"when\":\"date\",\"text\":\"string\"}}}");

		// custom object type names are qualified with the name of the spec that declares them
		assertClientSideJSON("{\"p\":{\"item\":[\"JSON_obj\",\"c.ct\"]},\"ftd\":{\"JSON_obj\":{\"c.ct\":{\"when\":\"Date\"}}}}",
			ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWriteHandlerFlagsAndConvertingArguments() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{},\"handlers\":{" + //
			"\"onIgnore\":{\"ignoreNGBlockDuplicateEvents\":true}," + //
			"\"onDate\":{\"parameters\":[{\"name\":\"text\",\"type\":\"string\"},{\"name\":\"when\",\"type\":\"date\"}]}," + //
			"\"onPlain\":{}}}");

		assertClientSideJSON("{\"h\":{\"onIgnore\":{\"iBDE\":true},\"onDate\":{\"1\":\"Date\"}}}", ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWriteApiReturnTypesArgumentsAndSyncFlag() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{},\"api\":{" + //
			"\"getDate\":{\"returns\":\"date\"}," + //
			"\"setDate\":{\"async\":true,\"parameters\":[{\"name\":\"when\",\"type\":\"date\"}]}," + //
			"\"fireAndForget\":{\"async\":true}," + //
			"\"plainSync\":{}}," + //
			"\"internalApi\":{\"hidden\":{\"returns\":\"date\"}}}");

		// a default (sync) api call, or one with a return value, must tell the client that the server expects a return value ("srv")
		assertClientSideJSON("{\"a\":{" + //
			"\"getDate\":{\"r\":\"Date\",\"srv\":true}," + //
			"\"setDate\":{\"0\":\"Date\"}," + //
			"\"plainSync\":{\"srv\":true}," + //
			"\"hidden\":{\"r\":\"Date\",\"srv\":true}}}", ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldWriteNothingForOnlyAsyncApiWithoutTypes() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{},\"api\":{\"fireAndForget\":{\"async\":true}}}");

		assertNull(ClientSideTypeCache.buildClientSideTypesFor(spec));
	}

	@Test
	public void shouldCacheBuiltWriterPerSpecName()
	{
		ClientSideTypeCache cache = new ClientSideTypeCache();
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{\"when\":\"date\"}}");

		EmbeddableJSONWriter first = cache.getClientSideSpecFor(spec);

		assertNotNull(first);
		assertSame(first, cache.getClientSideSpecFor(spec));
	}

	@Test
	public void shouldRebuildAfterClearOfOneSpecOrAll()
	{
		ClientSideTypeCache cache = new ClientSideTypeCache();
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"definition\":\"c.js\",\"model\":{\"when\":\"date\"}}");
		WebObjectSpecification other = parse("{\"name\":\"o\",\"definition\":\"o.js\",\"model\":{\"when\":\"date\"}}");
		EmbeddableJSONWriter first = cache.getClientSideSpecFor(spec);
		EmbeddableJSONWriter otherFirst = cache.getClientSideSpecFor(other);

		cache.clear("c");

		assertNotSame(first, cache.getClientSideSpecFor(spec));
		assertSame(otherFirst, cache.getClientSideSpecFor(other));

		cache.clear();

		assertNotSame(otherFirst, cache.getClientSideSpecFor(other));
	}
}
