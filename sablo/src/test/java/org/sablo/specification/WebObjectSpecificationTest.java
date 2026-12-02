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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.WebObjectSpecification.PushToServerEnum;
import org.sablo.specification.WebObjectSpecification.SourceOfCodeExtractedDocs;
import org.sablo.specification.property.CustomJSONArrayType;
import org.sablo.specification.property.CustomVariableArgsType;
import org.sablo.specification.property.ICustomType;
import org.sablo.specification.property.IPropertyType;
import org.sablo.specification.property.types.BooleanPropertyType;
import org.sablo.specification.property.types.FunctionPropertyType;
import org.sablo.specification.property.types.ObjectPropertyType;
import org.sablo.specification.property.types.StringPropertyType;

/**
 * Unit tests for parsing .spec files in {@link WebObjectSpecification}: the general attributes, properties and their configuration, custom types, handlers and
 * api functions, urls and the deprecation / documentation state.
 */
@SuppressWarnings("nls")
public class WebObjectSpecificationTest
{
	private final IPackageReader reader = mock(IPackageReader.class);

	@BeforeEach
	public void setUp()
	{
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
	}

	private WebObjectSpecification parse(String json)
	{
		return WebObjectSpecification.parseSpec(json, "pkg", reader, null);
	}

	private static String typeNameOf(PropertyDescription pd)
	{
		return pd.getType().getName();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// general attributes

	@Test
	public void shouldParseMinimalSpecWithDefaults()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\"}");

		assertEquals("comp", spec.getName());
		assertEquals("comp", spec.getScriptingName());
		assertEquals("pkg", spec.getPackageName());
		assertEquals("comp", spec.getDisplayName()); // without a display name the name is shown
		assertNull(spec.getCategoryName());
		assertNull(spec.getIcon());
		assertNull(spec.getPreview());
		assertNull(spec.getDefinition());
		assertNull(spec.getStyleVariantCategory());
		assertNull(spec.getReplacement());
		assertEquals(0, spec.getLibraries().length());
		assertEquals(0, spec.getKeywords().length());
		assertTrue(spec.supportGrouping()); // grouping is allowed unless the spec says otherwise
		assertTrue(spec.getHandlers().isEmpty());
		assertTrue(spec.getApiFunctions().isEmpty());
		assertTrue(spec.getInternalApiFunctions().isEmpty());
		assertTrue(spec.getDeclaredCustomObjectTypes().isEmpty());
		assertNotNull(spec.getNG2Config());
		assertEquals("comp", spec.toString());
	}

	@Test
	public void shouldParseAllGeneralAttributes()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","displayName":"My comp","categoryName":"Input","styleVariantCategory":"input","icon":"icon.png","preview":"preview.png",
			 "definition":"pkg/comp.js","libraries":[{"name":"lib","url":"lib.js"}],"keywords":["a","b"],"group":false,
			 "ng2Config":{"packageName":"@my/pkg","entryPoint":"dist/entry","serviceName":"MyService","moduleName":"MyModule"}}
			""");

		assertEquals("My comp", spec.getDisplayName());
		assertEquals("Input", spec.getCategoryName());
		assertEquals("input", spec.getStyleVariantCategory());
		assertEquals("icon.png", spec.getIcon());
		assertEquals("preview.png", spec.getPreview());
		assertEquals("pkg/comp.js", spec.getDefinition());
		assertEquals(1, spec.getLibraries().length());
		assertEquals(2, spec.getKeywords().length());
		assertFalse(spec.supportGrouping());
		assertEquals("@my/pkg", spec.getNG2Config().getPackageName());
		assertEquals("dist/entry", spec.getNG2Config().getEntryPoint());
		assertEquals("MyService", spec.getNG2Config().getServiceName());
		assertEquals("MyModule", spec.getNG2Config().getModuleName());
	}

	@Test
	public void shouldParseWithoutReader()
	{
		WebObjectSpecification spec = WebObjectSpecification.parseSpec("{\"name\":\"my-comp\"}", "pkg", null, null);

		assertEquals("my-comp", spec.getScriptingName()); // without a package type the name is used as it is
	}

	@Test
	public void shouldMakeScriptingNameOfServicesJavascriptFriendly()
	{
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_SERVICE);

		WebObjectSpecification spec = parse("{\"name\":\"my-svc\"}");

		assertEquals("my-svc", spec.getName());
		assertEquals("mySvc", spec.getScriptingName());
	}

	@Test
	public void shouldFailOnSpecWithoutNameOrWithInvalidJson()
	{
		assertThrows(JSONException.class, () -> parse("{\"displayName\":\"nameless\"}"));
		assertThrows(JSONException.class, () -> parse("this is not json"));
	}

	@Test
	public void shouldLetProviderAddDefaultComponentProperties()
	{
		IDefaultComponentPropertiesProvider provider = mock(IDefaultComponentPropertiesProvider.class);
		doAnswer(invocation -> {
			Map<String, PropertyDescription> properties = invocation.getArgument(0);
			properties.put("visible", new PropertyDescriptionBuilder().withName("visible").withType(BooleanPropertyType.INSTANCE).build());
			return null;
		}).when(provider).addDefaultComponentProperties(org.mockito.ArgumentMatchers.anyMap());

		WebObjectSpecification spec = WebObjectSpecification.parseSpec("{\"name\":\"comp\",\"model\":{\"text\":\"string\"}}", "pkg", reader, provider);

		assertNotNull(spec.getProperty("visible"));
		assertNotNull(spec.getProperty("text"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// urls

	@Test
	public void shouldResolveServerScriptsThroughReader() throws Exception
	{
		URL script = URI.create("http://localhost/server.js").toURL();
		URL scriptNG2 = URI.create("http://localhost/server_ng2.js").toURL();
		when(reader.getUrlForPath("/server.js")).thenReturn(script);
		when(reader.getUrlForPath("/server_ng2.js")).thenReturn(scriptNG2);

		WebObjectSpecification spec = parse("""
			{"name":"comp","serverscript":"pkg/server.js","ng2Config":{"dependencies":{"serverscript":"pkg/server_ng2.js"}}}
			""");

		assertSame(script, spec.getServerScript(false));
		assertSame(scriptNG2, spec.getServerScript(true));
	}

	@Test
	public void shouldUseSameServerScriptForNG2WhenThereIsNoSpecificOne() throws Exception
	{
		URL script = URI.create("http://localhost/server.js").toURL();
		when(reader.getUrlForPath("/server.js")).thenReturn(script);

		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"serverscript\":\"pkg/server.js\"}");

		assertSame(script, spec.getServerScript(false));
		assertSame(script, spec.getServerScript(true));
	}

	@Test
	public void shouldSurviveBrokenServerScriptAndDocUrls() throws Exception
	{
		when(reader.getUrlForPath(anyString())).thenThrow(new MalformedURLException("expected by the test"));

		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"serverscript\":\"pkg/server.js\",\"doc\":\"pkg/doc.js\"}");

		assertNull(spec.getServerScript(false));
		assertNull(spec.getDocFileURL());
	}

	@Test
	public void shouldResolveDocFile() throws Exception
	{
		URL doc = URI.create("http://localhost/doc.js").toURL();
		when(reader.getUrlForPath("/doc.js")).thenReturn(doc);

		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"doc\":\"pkg/doc.js\"}");

		assertSame(doc, spec.getDocFileURL());
	}

	@Test
	public void shouldKeepDocFileOnlyWhenItExists() throws Exception
	{
		when(reader.getUrlForPath("/doc.js")).thenReturn(null);

		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"doc\":\"pkg/doc.js\"}");

		assertNull(spec.getDocFileURL());
	}

	@Test
	public void shouldStoreUrls() throws Exception
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\"}");
		URL url = URI.create("http://localhost/x").toURL();

		spec.setSpecURL(url);
		spec.setDefinitionFileURL(url);
		spec.setDocFileURL(url);
		spec.setServerScript(url, null);

		assertSame(url, spec.getSpecURL());
		assertSame(url, spec.getDefinitionURL());
		assertSame(url, spec.getDocFileURL());
		assertSame(url, spec.getServerScript(true));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// deprecation and documentation state

	@Test
	public void shouldNotBeDeprecatedByDefault()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\"}");

		assertFalse(spec.isDeprecated());
	}

	@Test
	public void shouldBeDeprecatedWhenItHasDeprecatedTextOrReplacement()
	{
		WebObjectSpecification withText = parse("{\"name\":\"comp\",\"deprecated\":\"do not use\"}");
		WebObjectSpecification replaced = parse("{\"name\":\"comp\",\"replacement\":\"newcomp\"}");

		assertTrue(withText.isDeprecated());
		assertTrue(replaced.isDeprecated());
		assertEquals("newcomp", replaced.getReplacement());
		assertTrue(replaced.getDeprecatedMessage().contains("Use 'newcomp'"));
	}

	@Test
	public void shouldNotBeDeprecatedByEmptyReplacement()
	{
		WebObjectSpecification emptyReplacement = parse("{\"name\":\"comp\",\"replacement\":\"\"}");
		WebObjectSpecification emptyReplacementButDeprecated = parse("{\"name\":\"comp\",\"replacement\":\"\",\"deprecated\":\"do not use\"}");

		assertFalse(emptyReplacement.isDeprecated());
		assertFalse(emptyReplacement.getDeprecatedMessage().contains("Use"));
		assertTrue(emptyReplacementButDeprecated.isDeprecated()); // the deprecated text still counts
		assertFalse(emptyReplacementButDeprecated.getDeprecatedMessage().contains("Use"));
		assertTrue(emptyReplacementButDeprecated.getDeprecatedMessage().contains("do not use"));
	}

	@Test
	public void shouldTrackWhereExtractedDocsComeFrom()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\"}");
		assertFalse(spec.areDocsAlreadyExtractedFromCode(false));
		assertFalse(spec.areDocsAlreadyExtractedFromCode(true));

		spec.setDocsWereExtractedFromCode(SourceOfCodeExtractedDocs.NG1_CLIENT_AND_SERVER_SIDE_SCRIPT);
		assertTrue(spec.areDocsAlreadyExtractedFromCode(false));
		assertFalse(spec.areDocsAlreadyExtractedFromCode(true));

		spec.setDocsWereExtractedFromCode(SourceOfCodeExtractedDocs.TITANIUM_CLIENT_AND_SERVER_SIDE_SCRIPT);
		assertFalse(spec.areDocsAlreadyExtractedFromCode(false));
		assertTrue(spec.areDocsAlreadyExtractedFromCode(true));

		spec.setDocsWereExtractedFromCode(SourceOfCodeExtractedDocs.DEDICATED_DOC_SCRIPT_FILE); // a dedicated docs file always wins
		assertTrue(spec.areDocsAlreadyExtractedFromCode(false));
		assertTrue(spec.areDocsAlreadyExtractedFromCode(true));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// properties

	@Test
	public void shouldParsePropertiesGivenAsTypeNameOrAsObject()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"model\":{\"text\":\"string\",\"count\":{\"type\":\"int\"}}}");

		assertEquals("string", typeNameOf(spec.getProperty("text")));
		assertEquals("int", typeNameOf(spec.getProperty("count")));
		assertEquals(Set.of("text", "count"), spec.getAllPropertiesNames());
	}

	@Test
	public void shouldParseStandardPropertyConfiguration()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","model":{"p":{"type":"int","default":5,"initialValue":6,"pushToServer":"deep","tags":{"scope":"private"},
			 "deprecated":"old","values":[1,2,3]}}}
			""");

		PropertyDescription p = spec.getProperty("p");

		assertTrue(p.hasDefault());
		assertEquals(Integer.valueOf(5), p.getDefaultValue());
		assertEquals(Integer.valueOf(6), p.getInitialValue());
		assertEquals(PushToServerEnum.deep, p.getPushToServerAsDeclaredInSpecFile());
		assertEquals("private", p.getTag("scope"));
		assertEquals("old", p.getDeprecated());
		assertEquals(List.of(1, 2, 3), p.getValues());
	}

	@Test
	public void shouldHaveNoDeclaredValuesForPropertyWithoutConfiguration()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"model\":{\"p\":\"string\"}}");

		PropertyDescription p = spec.getProperty("p");

		assertFalse(p.hasDefault());
		assertNull(p.getPushToServerAsDeclaredInSpecFile());
		assertTrue(p.getValues().isEmpty());
		assertNull(p.getDeprecated());
	}

	@Test
	public void shouldParseArrayAndVarArgsProperties()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","model":{"list":"string[]","rest":"string...",
			 "listWithConfig":{"type":"int[]","pushToServer":"allow","elementConfig":{"pushToServer":"reject","default":1}}}}
			""");

		assertInstanceOf(CustomJSONArrayType.class, spec.getProperty("list").getType());
		assertInstanceOf(CustomVariableArgsType.class, spec.getProperty("rest").getType());
		IPropertyType< ? > withConfig = spec.getProperty("listWithConfig").getType();
		assertInstanceOf(CustomJSONArrayType.class, withConfig);
		assertEquals(PushToServerEnum.allow, spec.getProperty("listWithConfig").getPushToServerAsDeclaredInSpecFile());
		PropertyDescription element = ((ICustomType< ? >)withConfig).getCustomJSONTypeDefinition();
		assertEquals("int", typeNameOf(element));
		assertEquals(PushToServerEnum.reject, element.getPushToServerAsDeclaredInSpecFile());
		assertTrue(element.hasDefault());
		PropertyDescription plainElement = ((ICustomType< ? >)spec.getProperty("list").getType()).getCustomJSONTypeDefinition();
		assertEquals("string", typeNameOf(plainElement));
		assertEquals(WebObjectSpecification.ARRAY_ELEMENT_PD_NAME, plainElement.getName());
	}

	@Test
	public void shouldFallBackToObjectTypeForUnknownTypeNames()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","model":{"unknown":"nosuchtype","dataprovider":"\u0024{dataproviderType}","unknownArray":"nosuchtype[]"}}
			""");

		assertSame(ObjectPropertyType.INSTANCE, spec.getProperty("unknown").getType());
		assertSame(ObjectPropertyType.INSTANCE, spec.getProperty("dataprovider").getType());
		assertInstanceOf(CustomJSONArrayType.class, spec.getProperty("unknownArray").getType());
	}

	@Test
	public void shouldIgnorePropertiesWithValuesThatAreNoTypeDefinition()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"model\":{\"number\":5,\"object\":{\"noType\":true},\"ok\":\"string\"}}");

		assertNull(spec.getProperty("number"));
		assertNull(spec.getProperty("object"));
		assertNotNull(spec.getProperty("ok"));
	}

	@Test
	public void shouldParseBooleanDeprecatedFlagAsProperty()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"model\":{\"deprecated\":true}}");

		assertEquals(BooleanPropertyType.TYPE_NAME, typeNameOf(spec.getProperty("deprecated")));
	}

	@Test
	public void shouldParseHandlerEntriesAsFunctionProperties()
	{
		Map<String, PropertyDescription> properties = WebObjectSpecification.parseProperties("handlers",
			new JSONObject("{\"handlers\":{\"onClick\":{\"parameters\":[]}}}"), null, "comp");

		assertEquals(FunctionPropertyType.TYPE_NAME, typeNameOf(properties.get("onClick")));
		assertTrue(WebObjectSpecification.parseProperties("missing", new JSONObject("{}"), null, "comp").isEmpty());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// custom types

	@Test
	public void shouldParseCustomTypesWithQualifiedNames()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","model":{"item":"ct","items":"ct[]"},
			 "types":{"ct":{"text":"string","when":"date"},"withModel":{"model":{"count":"int"},"tags":{"scope":"private"}}}}
			""");

		Map<String, ICustomType< ? >> types = spec.getDeclaredCustomObjectTypes();

		assertEquals(Set.of("ct", "withModel"), types.keySet());
		assertEquals("comp.ct", types.get("ct").getName());
		assertEquals(Set.of("text", "when"), Set.copyOf(types.get("ct").getCustomJSONTypeDefinition().getAllPropertiesNames()));
		assertEquals(Set.of("count"), Set.copyOf(types.get("withModel").getCustomJSONTypeDefinition().getAllPropertiesNames()));
		assertEquals("private", types.get("withModel").getCustomJSONTypeDefinition().getTag("scope"));
		assertSame(types.get("ct"), spec.getProperty("item").getType()); // properties can use types of the same spec
	}

	@Test
	public void shouldLinkTypeToItsParentWhenItExtendsAnother()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","types":{"base":{"model":{"a":"string"}},"child":{"extends":"base","model":{"b":"int"}},
			 "orphan":{"extends":"somewhere.else","model":{"c":"int"}}}}
			""");

		Map<String, ICustomType< ? >> types = spec.getDeclaredCustomObjectTypes();

		assertSame(types.get("base"), types.get("child").getParent());
		assertNull(types.get("orphan").getParent());
		assertEquals("somewhere.else", types.get("orphan").getExtends()); // can be resolved later, when that type is known
	}

	@Test
	public void shouldParseServerSideApiOfCustomType()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","types":{"ct":{"model":{"a":"string"},"serversideapi":{"doIt":{"parameters":[{"name":"x","type":"string"}]}}}}}
			""");

		ICustomType< ? > type = spec.getDeclaredCustomObjectTypes().get("ct");

		assertNotNull(type.getApiFunction("doIt"));
		assertEquals(1, type.getApiFunction("doIt").getParameters().getDefinedArgsCount());
		assertEquals(1, type.getApiFunctions().size());
	}

	@Test
	public void shouldParseTypesOfAnyJsonContainer()
	{
		Map<String, ICustomType< ? >> types = WebObjectSpecification.getTypes(new JSONObject("{\"types\":{\"ct\":{\"a\":\"string\"}}}"));

		assertEquals("ct", types.get("ct").getName()); // no spec name to qualify it with
		assertTrue(WebObjectSpecification.getTypes(new JSONObject("{}")).isEmpty());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// handlers and api functions

	@Test
	public void shouldParseHandlersAndKeepThemInPropertyNames()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","model":{"text":"string"},"handlers":{"onClick":{"ignoreNGBlockDuplicateEvents":true,"private":true,"deprecated":"old",
			 "allowaccess":"visible,enabled","doc":"clicked","parameters":[{"name":"event","type":"string"}],"returns":"boolean"},"onPlain":{}}}
			""");

		WebObjectHandlerFunctionDefinition onClick = spec.getHandler("onClick");

		assertEquals(Set.of("onClick", "onPlain"), spec.getHandlers().keySet());
		assertEquals(Set.of("text", "onClick", "onPlain"), spec.getAllPropertiesNames());
		assertTrue(onClick.shouldIgnoreNGBlockDuplicateEvents());
		assertTrue(onClick.isPrivate());
		assertEquals("old", onClick.getDeprecated());
		assertEquals("visible,enabled", onClick.getAllowAccess());
		assertEquals("clicked", onClick.getDocumentation());
		assertEquals(1, onClick.getParameters().getDefinedArgsCount());
		assertEquals("boolean", typeNameOf(onClick.getReturnType()));
		assertFalse(spec.getHandler("onPlain").shouldIgnoreNGBlockDuplicateEvents());
		assertNull(spec.getHandler("nope"));
	}

	@Test
	public void shouldAcceptHandlersGivenAsPlainFunctionDeclaration()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"handlers\":{\"onClick\":\"function\"},\"api\":{\"doIt\":\"function\"}}");

		assertNotNull(spec.getHandler("onClick"));
		assertEquals(FunctionPropertyType.TYPE_NAME, typeNameOf(spec.getHandler("onClick").getAsPropertyDescription()));
		assertNotNull(spec.getApiFunction("doIt"));
	}

	@Test
	public void shouldParseApiAndInternalApiFunctions()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","api":{"show":{},"hide":{}},"internalApi":{"secret":{}}}
			""");

		assertEquals(Set.of("show", "hide"), spec.getApiFunctions().keySet());
		assertEquals(Set.of("secret"), spec.getInternalApiFunctions().keySet());
		assertNotNull(spec.getApiFunction("show"));
		assertNotNull(spec.getInternalApiFunction("secret"));
		assertNull(spec.getApiFunction("secret"));
		assertNull(spec.getInternalApiFunction("show"));
	}

	@Test
	public void shouldParseApiFunctionOptions()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","api":{
			 "plain":{},
			 "blocking":{"blockEventProcessing":true},
			 "delayed":{"delayUntilFormLoads":true},
			 "delayedOld":{"delayUntilFormLoad":true},
			 "later":{"async":true},
			 "now":{"async-now":true},
			 "exclusive":{"globalExclusive":true},
			 "discarding":{"discardPreviouslyQueuedSimilarCalls":true},
			 "documented":{"description":"old style","doc":"new style","private":true,"deprecated":"gone","allowaccess":"x"},
			 "custom":{"someOwnOption":"value"}}}
			""");

		assertTrue(spec.getApiFunction("plain").isSync());
		assertTrue(spec.getApiFunction("blocking").getBlockEventProcessing());
		assertTrue(spec.getApiFunction("delayed").shouldDelayUntilFormLoads());
		assertTrue(spec.getApiFunction("delayedOld").shouldDelayUntilFormLoads()); // the old spelling still works
		assertTrue(spec.getApiFunction("later").isAsync());
		assertFalse(spec.getApiFunction("later").isSync());
		assertTrue(spec.getApiFunction("now").isAsyncNow());
		assertTrue(spec.getApiFunction("exclusive").shouldDiscardPreviouslyQueuedSimilarCalls());
		assertTrue(spec.getApiFunction("discarding").shouldDiscardPreviouslyQueuedSimilarCalls());
		WebObjectApiFunctionDefinition documented = spec.getApiFunction("documented");
		assertEquals("new style", documented.getDocumentation()); // 'doc' replaces the deprecated 'description'
		assertTrue(documented.isPrivate());
		assertEquals("gone", documented.getDeprecated());
		assertEquals("x", documented.getAllowAccess());
		assertEquals("value", spec.getApiFunction("custom").getCustomConfigOptions().getString("someOwnOption"));
		assertNull(spec.getApiFunction("plain").getCustomConfigOptions());
	}

	@Test
	public void shouldParseParametersAndReturnTypesOfFunctions()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","api":{
			 "typed":{"parameters":[{"name":"a","type":"string"},{"name":"b","type":"int","optional":true},{"name":"c","type":"string[]"}],"returns":"date"},
			 "objectTyped":{"parameters":[{"name":"p","type":{"type":"string"}}],"returns":{"type":"int[]"}},
			 "variable":{"parameters":[{"name":"a","type":"string"},{"name":"rest","type":"int..."}]}}}
			""");

		IFunctionParameters typed = spec.getApiFunction("typed").getParameters();
		assertEquals(3, typed.getDefinedArgsCount());
		assertEquals("string", typeNameOf(typed.getParameterDefinition(0)));
		assertEquals("a", typed.getParameterDefinition(0).getName());
		assertFalse(typed.getParameterDefinition(0).isOptional());
		assertTrue(typed.getParameterDefinition(1).isOptional());
		assertInstanceOf(CustomJSONArrayType.class, typed.getParameterDefinition(2).getType());
		assertFalse(typed.isVarArgs());
		assertEquals("date", typeNameOf(spec.getApiFunction("typed").getReturnType()));

		IFunctionParameters objectTyped = spec.getApiFunction("objectTyped").getParameters();
		assertEquals("string", typeNameOf(objectTyped.getParameterDefinition(0)));
		assertInstanceOf(CustomJSONArrayType.class, spec.getApiFunction("objectTyped").getReturnType().getType());

		IFunctionParameters variable = spec.getApiFunction("variable").getParameters();
		assertInstanceOf(CustomVariableArgsType.class, variable.getParameterDefinition(1).getType());
		assertTrue(variable.isVarArgs());
	}

	@Test
	public void shouldParseOverloadsOfApiFunctions()
	{
		WebObjectSpecification spec = parse("""
			{"name":"comp","api":{"show":{"parameters":[{"name":"a","type":"string"}],
			 "overloads":[{"parameters":[]},{"parameters":[{"name":"a","type":"string"},{"name":"b","type":"int"}]}]}}}
			""");

		List<WebObjectApiFunctionDefinition> overloads = spec.getApiFunction("show").getOverloads();

		assertEquals(2, overloads.size());
		assertEquals(0, overloads.get(0).getParameters().getDefinedArgsCount());
		assertEquals(2, overloads.get(1).getParameters().getDefinedArgsCount());
	}

	@Test
	public void shouldIgnoreOptionThatDoesNotFitTheKindOfFunction()
	{
		// 'ignoreNGBlockDuplicateEvents' only exists for handlers and 'async' only for api functions; the wrong combination is logged and then ignored
		WebObjectSpecification spec = assertDoesNotThrow(() -> parse("""
			{"name":"comp","handlers":{"onClick":{"async":true}},"api":{"doIt":{"ignoreNGBlockDuplicateEvents":true}}}
			"""));

		assertNotNull(spec.getHandler("onClick"));
		assertNotNull(spec.getApiFunction("doIt"));
		assertTrue(spec.getApiFunction("doIt").isSync());
	}

	@Test
	public void shouldAddHandlersInBulk()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\"}");
		Map<String, WebObjectHandlerFunctionDefinition> handlers = new HashMap<>();
		handlers.put("onA", new WebObjectHandlerFunctionDefinition("onA"));
		handlers.put("onB", new WebObjectHandlerFunctionDefinition("onB"));

		spec.putAllHandlers(handlers);

		assertEquals(Set.of("onA", "onB"), spec.getHandlers().keySet());
		assertNotNull(spec.getHandler("onB"));
	}

	@Test
	public void shouldKeepStringPropertyTypeInstanceForPlainStrings()
	{
		WebObjectSpecification spec = parse("{\"name\":\"comp\",\"model\":{\"text\":\"string\"}}");

		assertSame(StringPropertyType.INSTANCE, spec.getProperty("text").getType());
	}
}
