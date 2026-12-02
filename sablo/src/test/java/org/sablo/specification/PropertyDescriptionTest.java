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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.WebObjectSpecification.PushToServerEnum;
import org.sablo.specification.property.IPropertyType;
import org.sablo.specification.property.IPropertyWithAttachDependencies;
import org.sablo.specification.property.types.StringPropertyType;
import org.sablo.specification.property.types.TypesRegistry;

/**
 * Unit tests for {@link PropertyDescription}: the settings, equality, nested property lookup, filtering, deprecation, description text and the
 * dependency based ordering of child properties.
 */
@SuppressWarnings("nls")
public class PropertyDescriptionTest
{
	// ---------------------------------------------------------------------------------------------------------------------------------------
	// test types

	private static class PlainType implements IPropertyType<Object>
	{
		private final String name;

		PlainType(String name)
		{
			this.name = name;
		}

		@Override
		public String getName()
		{
			return name;
		}

		@Override
		public Object parseConfig(JSONObject config)
		{
			return config;
		}

		@Override
		public Object defaultValue(PropertyDescription pd)
		{
			return null;
		}

		@Override
		public boolean isProtecting()
		{
			return false;
		}

		@Override
		public boolean isBuiltinType()
		{
			return false;
		}
	}

	/** a type whose values have to be attached after the values of the properties it names (or after all others) */
	private static class DependentType extends PlainType implements IPropertyWithAttachDependencies<Object>
	{
		private final String[] dependencies;

		DependentType(String name, String... dependencies)
		{
			super(name);
			this.dependencies = dependencies;
		}

		@Override
		public String[] getDependencies(PropertyDescription pd)
		{
			return dependencies;
		}
	}

	/** a type that can yield to the string type */
	private static class YieldingType extends PlainType implements IYieldingType<Object, String>
	{
		private final boolean yield;

		YieldingType(boolean yield)
		{
			super("yielding");
			this.yield = yield;
		}

		@Override
		public IPropertyType< ? > yieldToOtherIfNeeded(String propertyName, YieldDescriptionArguments parameters)
		{
			if (!yield) return this;
			parameters.setConfig("config-of-yielded-to-type");
			return StringPropertyType.INSTANCE;
		}

		@Override
		public IPropertyType<String> getPossibleYieldType()
		{
			return StringPropertyType.INSTANCE;
		}
	}

	private static PropertyDescriptionBuilder builder(String name, IPropertyType< ? > type)
	{
		return new PropertyDescriptionBuilder().withName(name).withType(type);
	}

	private static PropertyDescription pd(String name, IPropertyType< ? > type)
	{
		return builder(name, type).build();
	}

	private static WebObjectSpecification parse(String json)
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		return WebObjectSpecification.parseSpec(json, "pkg", reader, null);
	}

	private static List<String> names(java.util.Collection<PropertyDescription> pds)
	{
		return pds.stream().map(PropertyDescription::getName).sorted().collect(Collectors.toList());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// settings

	@Test
	public void shouldExposeAllSettingsOfTheBuiltDescription()
	{
		JSONObject tags = new JSONObject("{\"scope\":\"private\",\"serveronly\":true,\"doc\":\"documentation\"}");

		PropertyDescription p = builder("p", StringPropertyType.INSTANCE).withConfig("cfg").withDefaultValue("def").withInitialValue("init").withHasDefault(true)
			.withValues(List.of("a", "b")).withPushToServer(PushToServerEnum.deep).withTags(tags).withOptional(true).withDeprecated("old").build();

		assertEquals("p", p.getName());
		assertSame(StringPropertyType.INSTANCE, p.getType());
		assertEquals("cfg", p.getConfig());
		assertEquals("def", p.getDefaultValue());
		assertEquals("init", p.getInitialValue());
		assertTrue(p.hasDefault());
		assertEquals(List.of("a", "b"), p.getValues());
		assertEquals(PushToServerEnum.deep, p.getPushToServer());
		assertEquals(PushToServerEnum.deep, p.getPushToServerAsDeclaredInSpecFile());
		assertTrue(p.isOptional());
		assertEquals("old", p.getDeprecated());
		assertEquals("private", p.getTag("scope"));
		assertTrue(p.hasTag("scope"));
		assertFalse(p.hasTag("other"));
		assertNull(p.getTag("other"));
		assertTrue(p.isServerOnly());
		assertEquals("documentation", p.getDescriptionRaw());
	}

	@Test
	public void shouldHaveSafeDefaultsForADescriptionWithoutSettings()
	{
		PropertyDescription p = pd("p", StringPropertyType.INSTANCE);

		assertFalse(p.hasDefault());
		assertFalse(p.isOptional());
		assertFalse(p.isServerOnly());
		assertFalse(p.hasTag("any"));
		assertNull(p.getTag("any"));
		assertNull(p.getDeprecated());
		assertNull(p.getDescriptionRaw());
		assertTrue(p.getValues().isEmpty());
		assertNull(p.getPushToServerAsDeclaredInSpecFile());
		assertEquals(PushToServerEnum.reject, p.getPushToServer()); // what is not declared is rejected
		assertThrows(UnsupportedOperationException.class, () -> p.getValues().add("x"));
	}

	@Test
	public void shouldCopyTagsDeeply()
	{
		assertNull(pd("p", StringPropertyType.INSTANCE).copyOfTags());

		PropertyDescription p = builder("p", StringPropertyType.INSTANCE).withTags(new JSONObject("{\"a\":1}")).build();
		JSONObject copy = p.copyOfTags();
		copy.put("b", 2);

		assertNotSame(copy, p.copyOfTags());
		assertFalse(p.hasTag("b"));
		assertEquals(Integer.valueOf(1), copy.get("a"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// equality

	@Test
	public void shouldBeEqualWhenNameTypeConfigAndDefaultAreEqual()
	{
		PropertyDescription a = builder("p", StringPropertyType.INSTANCE).withConfig("c").withDefaultValue("d").build();
		PropertyDescription same = builder("p", StringPropertyType.INSTANCE).withConfig("c").withDefaultValue("d").withPushToServer(PushToServerEnum.allow).build();

		assertEquals(a, a);
		assertEquals(a, same); // the other settings are not part of the identity
		assertEquals(a.hashCode(), same.hashCode());
	}

	@Test
	public void shouldDifferWhenNameTypeConfigOrDefaultDiffer()
	{
		PropertyDescription a = builder("p", StringPropertyType.INSTANCE).withConfig("c").withDefaultValue("d").build();

		assertNotEquals(a, builder("q", StringPropertyType.INSTANCE).withConfig("c").withDefaultValue("d").build());
		assertNotEquals(a, builder("p", TypesRegistry.getType("int")).withConfig("c").withDefaultValue("d").build());
		assertNotEquals(a, builder("p", StringPropertyType.INSTANCE).withConfig("other").withDefaultValue("d").build());
		assertNotEquals(a, builder("p", StringPropertyType.INSTANCE).withConfig("c").withDefaultValue("other").build());
		assertNotEquals(a, builder("p", StringPropertyType.INSTANCE).withConfig("c").build());
		assertNotEquals(a, builder("p", StringPropertyType.INSTANCE).withDefaultValue("d").build());
		assertNotEquals(builder("p", StringPropertyType.INSTANCE).build(), a);
		assertNotEquals(a, null);
		assertNotEquals(a, "p");
		assertNotEquals(a, parse("{\"name\":\"p\"}")); // another class
	}

	@Test
	public void shouldHandleMissingNameInEquality()
	{
		PropertyDescription nameless = builder(null, StringPropertyType.INSTANCE).build();

		assertEquals(nameless, builder(null, StringPropertyType.INSTANCE).build());
		assertNotEquals(nameless, pd("p", StringPropertyType.INSTANCE));
		assertNotEquals(pd("p", StringPropertyType.INSTANCE), nameless);
		assertDoesNotThrow(nameless::hashCode);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// children

	private PropertyDescription parentWithChildren()
	{
		return builder("parent", StringPropertyType.INSTANCE) //
			.withProperty("s1", pd("s1", StringPropertyType.INSTANCE)) //
			.withProperty("s2", builder("s2", StringPropertyType.INSTANCE).withTags(new JSONObject("{\"mark\":true}")).build()) //
			.withProperty("i", builder("i", TypesRegistry.getType("int")).withTags(new JSONObject("{\"mark\":true}")).build()) //
			.withProperty("y", pd("y", new YieldingType(false))) //
			.build();
	}

	@Test
	public void shouldFindChildPropertiesByType()
	{
		PropertyDescription parent = parentWithChildren();

		assertTrue(parent.hasChildProperties());
		assertEquals(List.of("i", "s1", "s2", "y"), names(parent.getProperties().values()));
		// the yielding child could have become a string property, so it is included unless that is switched off
		assertEquals(List.of("s1", "s2", "y"), names(parent.getProperties(StringPropertyType.INSTANCE)));
		assertEquals(List.of("s1", "s2", "y"), names(parent.getProperties(StringPropertyType.INSTANCE, true)));
		assertEquals(List.of("s1", "s2"), names(parent.getProperties(StringPropertyType.INSTANCE, false)));
		assertEquals(List.of("i"), names(parent.getProperties(TypesRegistry.getType("int"))));
	}

	@Test
	public void shouldFindChildPropertiesByTag()
	{
		PropertyDescription parent = parentWithChildren();

		assertEquals(List.of("i", "s2"), names(parent.getTaggedProperties("mark")));
		assertEquals(List.of("s2"), names(parent.getTaggedProperties("mark", StringPropertyType.INSTANCE)));
		assertTrue(parent.getTaggedProperties("none").isEmpty());
	}

	@Test
	public void shouldBeEmptyWithoutChildProperties()
	{
		PropertyDescription leaf = pd("leaf", StringPropertyType.INSTANCE);

		assertFalse(leaf.hasChildProperties());
		assertTrue(leaf.getProperties(StringPropertyType.INSTANCE).isEmpty());
		assertTrue(leaf.getProperties(StringPropertyType.INSTANCE, false).isEmpty());
		assertTrue(leaf.getTaggedProperties("x").isEmpty());
		assertTrue(leaf.getAllPropertiesNames().isEmpty());
		assertTrue(leaf.getProperties().isEmpty());
		assertTrue(leaf.getCustomJSONProperties().isEmpty());
		assertNull(leaf.getProperty("any"));
		assertTrue(leaf.getPropertyPath("any").isEmpty());
	}

	@Test
	public void shouldNotAllowModifyingChildProperties()
	{
		PropertyDescription parent = parentWithChildren();

		assertThrows(UnsupportedOperationException.class, () -> parent.getProperties().clear());
		assertThrows(UnsupportedOperationException.class, () -> parent.getAllPropertiesNames().clear());
	}

	@Test
	public void shouldYieldToOtherTypeWhenTypeWantsTo()
	{
		PropertyDescription yielded = builder("y", new YieldingType(true)).withConfig("original-config").withDefaultValue("d").build();
		YieldingType staying = new YieldingType(false);
		PropertyDescription notYielded = builder("y", staying).withConfig("original-config").build();

		assertSame(StringPropertyType.INSTANCE, yielded.getType());
		assertEquals("config-of-yielded-to-type", yielded.getConfig()); // the type that yielded can change the arguments
		assertEquals("d", yielded.getDefaultValue());
		assertSame(staying, notYielded.getType());
		assertEquals("original-config", notYielded.getConfig());
	}

	@Test
	public void shouldOnlyGiveCustomJsonChildren()
	{
		WebObjectSpecification spec = parse("{\"name\":\"c\",\"model\":{\"text\":\"string\",\"item\":\"ct\",\"items\":\"ct[]\"},\"types\":{\"ct\":{\"a\":\"string\"}}}");

		assertEquals(java.util.Set.of("item", "items"), spec.getCustomJSONProperties().keySet());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// nested property lookup

	private WebObjectSpecification nestedSpec()
	{
		return parse("""
			{"name":"c","model":{"text":"string","item":{"type":"ct","pushToServer":"allow"},"items":{"type":"ct[]","pushToServer":"allow"}},
			 "types":{"ct":{"name":"string","sub":"ct2[]","one":"ct2"},"ct2":{"deep":{"type":"int","pushToServer":"shallow"}}}}
			""");
	}

	@Test
	public void shouldFindSimpleAndNestedProperties()
	{
		WebObjectSpecification spec = nestedSpec();

		assertEquals("text", spec.getProperty("text").getName());
		assertEquals("name", spec.getProperty("item.name").getName());
		assertEquals("deep", spec.getProperty("item.one.deep").getName());
		assertEquals("deep", spec.getProperty("items[3].one.deep").getName());
		assertEquals("deep", spec.getProperty("items[3].sub[0].deep").getName());
		assertEquals("deep", spec.getProperty("items[].sub[].deep").getName()); // an empty index selects the element description
		assertEquals(WebObjectSpecification.ARRAY_ELEMENT_PD_NAME, spec.getProperty("items[0]").getName()); // the element description of an array has no name of its own
	}

	@Test
	public void shouldNotFindUnknownOrMalformedNestedProperties()
	{
		WebObjectSpecification spec = nestedSpec();

		assertNull(spec.getProperty("nope"));
		assertNull(spec.getProperty("item.nope"));
		assertNull(spec.getProperty("nope.name"));
		assertNull(spec.getProperty("nope[0]"));
		assertNull(spec.getProperty("items[x]")); // the index is not a number
		assertNull(spec.getProperty("items.name")); // an array needs an index
		assertNull(spec.getProperty("text.sub")); // a string has no children
		assertTrue(spec.getPropertyPath("nope").isEmpty());
		assertTrue(spec.getPropertyPath("items[x]").isEmpty());
	}

	@Test
	public void shouldGiveWholePathOfNestedProperty()
	{
		WebObjectSpecification spec = nestedSpec();

		List<PropertyDescription> path = spec.getPropertyPath("items[1].one.deep");

		assertEquals(List.of("items", WebObjectSpecification.ARRAY_ELEMENT_PD_NAME, "one", "deep"), path.stream().map(PropertyDescription::getName).collect(Collectors.toList()));
		assertEquals(List.of("text"), spec.getPropertyPath("text").stream().map(PropertyDescription::getName).collect(Collectors.toList()));
	}

	@Test
	public void shouldComputePushToServerOfRootAndNestedProperties()
	{
		WebObjectSpecification spec = nestedSpec();

		PropertyDescription.PDAndComputedPushToServer root = spec.computePushToServerForPropertyPathAndGetPD("items");
		PropertyDescription.PDAndComputedPushToServer nested = spec.computePushToServerForPropertyPathAndGetPD("items[0].one.deep");
		PropertyDescription.PDAndComputedPushToServer unknown = spec.computePushToServerForPropertyPathAndGetPD("nope");
		PropertyDescription.PDAndComputedPushToServer notDeclared = spec.computePushToServerForPropertyPathAndGetPD("text");

		assertEquals(PushToServerEnum.allow, root.pushToServer);
		assertEquals("items", root.pd.getName());
		assertEquals("deep", nested.pd.getName());
		assertNotNull(nested.pushToServer);
		assertNull(unknown.pd);
		assertEquals(PushToServerEnum.reject, unknown.pushToServer);
		assertEquals(PushToServerEnum.reject, notDeclared.pushToServer);
	}

	@Test
	public void shouldGiveChildPropertiesOfCustomType()
	{
		WebObjectSpecification spec = nestedSpec();

		assertEquals(Set.of("name", "sub", "one"), spec.getProperty("item").getProperties().keySet());
	}

	@Test
	public void shouldRecognizeArrayReturnTypes()
	{
		WebObjectSpecification spec = nestedSpec();

		assertTrue(spec.isArrayReturnType("items"));
		assertFalse(spec.isArrayReturnType("item"));
		assertFalse(spec.isArrayReturnType("text"));
		assertFalse(spec.isArrayReturnType("nope"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// deprecation and description

	@Test
	public void shouldTellWhenDeprecated()
	{
		assertFalse(pd("p", StringPropertyType.INSTANCE).isDeprecated());
		assertFalse(builder("p", StringPropertyType.INSTANCE).withDeprecated("false").build().isDeprecated());
		assertFalse(builder("p", StringPropertyType.INSTANCE).withDeprecated(" FALSE ").build().isDeprecated());
		assertTrue(builder("p", StringPropertyType.INSTANCE).withDeprecated("true").build().isDeprecated());
		assertTrue(builder("p", StringPropertyType.INSTANCE).withDeprecated("use q instead").build().isDeprecated());
	}

	@Test
	public void shouldOnlyGiveDeprecationMessageForRealMessages()
	{
		assertEquals("", pd("p", StringPropertyType.INSTANCE).getDeprecatedMessage());
		assertEquals("", builder("p", StringPropertyType.INSTANCE).withDeprecated("true").build().getDeprecatedMessage());
		assertEquals("", builder("p", StringPropertyType.INSTANCE).withDeprecated("false").build().getDeprecatedMessage());
		assertEquals("use q instead", builder("p", StringPropertyType.INSTANCE).withDeprecated("use q instead").build().getDeprecatedMessage());
	}

	@Test
	public void shouldProcessDescriptionWithDeprecationInfo()
	{
		PropertyDescription documented = builder("p", StringPropertyType.INSTANCE).withTags(new JSONObject("{\"doc\":\"does things\"}")).build();
		PropertyDescription deprecated = builder("p", StringPropertyType.INSTANCE).withTags(new JSONObject("{\"doc\":\"does things\"}")).withDeprecated("use q").build();
		PropertyDescription deprecatedWithoutDoc = builder("p", StringPropertyType.INSTANCE).withDeprecated("use q").build();

		assertEquals("does things", documented.getDescriptionProcessed(true, null));
		assertEquals("DOES THINGS", documented.getDescriptionProcessed(false, String::toUpperCase));
		assertEquals("<b>@deprecated</b>: use q<br/><br/>does things", deprecated.getDescriptionProcessed(true, null));
		assertEquals("<b>@deprecated</b>: USE Q<br/><br/>DOES THINGS", deprecated.getDescriptionProcessed(true, String::toUpperCase));
		assertEquals("does things", deprecated.getDescriptionProcessed(false, null)); // deprecation info only when asked for
		assertEquals("<b>@deprecated</b>: use q", deprecatedWithoutDoc.getDescriptionProcessed(true, null));
	}

	@Test
	public void shouldAllowChangingTheDescription()
	{
		PropertyDescription p = pd("p", StringPropertyType.INSTANCE);

		p.setDescription("new text");

		assertEquals("new text", p.getDescriptionRaw());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// text

	@Test
	public void shouldDescribeItself()
	{
		PropertyDescription p = builder("p", StringPropertyType.INSTANCE).withConfig("cfg").withDefaultValue("def").build();

		assertTrue(p.toString().startsWith("PropertyDescription[name: p, type: "));
		assertTrue(p.toString().contains("config: cfg"));
		assertTrue(p.toString().contains("default value: def"));
		assertEquals("PropertyDescription[name: p, type: 'string' type, config: cfg, default value: def]", p.toString(false));
		assertTrue(p.toStringWholeTree().contains("(no nested child properties)"));
	}

	@Test
	public void shouldDescribeWholeTree()
	{
		String tree = parentWithChildren().toStringWholeTree();

		assertTrue(tree.contains("s1: PropertyDescription[name: s1"));
		assertTrue(tree.contains("i: PropertyDescription[name: i"));
		assertEquals(4, tree.chars().filter(c -> c == '\n').count()); // one line for each child
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// order in which properties get attached

	private static Map<String, PropertyDescription> unsorted(Object... namesAndTypes)
	{
		Map<String, PropertyDescription> map = new HashMap<>();
		for (int i = 0; i < namesAndTypes.length; i += 2)
		{
			String name = (String)namesAndTypes[i];
			map.put(name, pd(name, (IPropertyType< ? >)namesAndTypes[i + 1]));
		}
		return map;
	}

	@Test
	public void shouldSortChildPropertiesSoThatDependenciesComeFirst()
	{
		PropertyDescription parent = builder("parent", StringPropertyType.INSTANCE).withProperties(unsorted( //
			"c", new DependentType("c-type", IPropertyWithAttachDependencies.DEPENDS_ON_ALL), // wants to be last
			"a", new DependentType("a-type", "b"), // needs b
			"b", new PlainType("b-type"), //
			"d", new PlainType("d-type"))).build();

		assertEquals(List.of("b", "d", "a", "c"), List.copyOf(parent.getAllPropertiesNames()));
		assertEquals(List.of("b", "d", "a", "c"), new ArrayList<>(new TreeSet<>(parent.getAttachComparator()) {
			private static final long serialVersionUID = 1L;
			{
				addAll(parent.getAllPropertiesNames());
			}
		}));
	}

	@Test
	public void shouldIgnoreDependenciesOnPropertiesThatDoNotExist()
	{
		PropertyDescription parent = builder("parent", StringPropertyType.INSTANCE).withProperties(unsorted( //
			"a", new DependentType("a-type", "missing"), //
			"b", new PlainType("b-type"))).build();

		assertEquals(List.of("a", "b"), List.copyOf(parent.getAllPropertiesNames())); // no dependency left, so alphabetical
	}

	@Test
	public void shouldSurviveCircularDependencies()
	{
		PropertyDescription parent = builder("parent", StringPropertyType.INSTANCE).withProperties(unsorted( //
			"x", new DependentType("x-type", "y"), //
			"y", new DependentType("y-type", "x"), //
			"z", new PlainType("z-type"))).build();

		assertEquals(Set.of("x", "y", "z"), Set.copyOf(parent.getAllPropertiesNames())); // every property is still there
		assertEquals(3, parent.getProperties().size());
	}
}
