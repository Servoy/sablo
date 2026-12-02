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

package org.sablo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.beans.PropertyChangeListener;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sablo.specification.PropertyDescription;
import org.sablo.specification.PropertyDescriptionBuilder;
import org.sablo.specification.property.ChangeAwareMap;
import org.sablo.specification.property.types.StringPropertyType;

/**
 * Unit tests for {@link CustomObjectContext}: properties of the custom object are kept in the object itself (or in a temporary map until the real map is
 * set), all other properties are delegated to the parent context.
 */
@SuppressWarnings({ "nls", "unchecked", "rawtypes" })
public class CustomObjectContextTest
{
	private IWebObjectContext parent;
	private PropertyDescription definition;
	private CustomObjectContext<Object, Object> context;
	private PropertyDescription ownPd;

	@BeforeEach
	public void setUp()
	{
		parent = mock(IWebObjectContext.class);
		ownPd = new PropertyDescriptionBuilder().withName("own").withType(StringPropertyType.INSTANCE).build();
		definition = new PropertyDescriptionBuilder().withName("def").withType(StringPropertyType.INSTANCE).withProperty("own", ownPd).build();
		context = new CustomObjectContext<>(definition, parent);
	}

	@Test
	public void shouldDelegateUnknownPropertiesToParent()
	{
		when(parent.getProperty("other")).thenReturn("fromParent");
		when(parent.setProperty("other", "v")).thenReturn(true);
		PropertyDescription otherPd = new PropertyDescriptionBuilder().withName("other").withType(StringPropertyType.INSTANCE).build();
		when(parent.getPropertyDescription("other")).thenReturn(otherPd);
		when(parent.getRawPropertyValue("other")).thenReturn("raw");

		assertEquals("fromParent", context.getProperty("other"));
		assertTrue(context.setProperty("other", "v"));
		assertSame(otherPd, context.getPropertyDescription("other"));
		assertEquals("raw", context.getRawPropertyValue("other"));
	}

	@Test
	public void shouldKeepValuesInTemporaryMapUntilRealMapIsSet()
	{
		assertNull(context.getProperty("own")); // nothing yet

		context.setProperty("own", "early");

		assertEquals("early", context.getProperty("own"));
		ChangeAwareMap map = mock(ChangeAwareMap.class);

		context.setPropertyValues(map);

		verify(map).put("own", "early"); // moved over
		assertSame(ownPd, context.getPropertyDescription("own"));
	}

	@Test
	public void shouldUseMapAfterItIsSet()
	{
		ChangeAwareMap map = mock(ChangeAwareMap.class);
		when(map.get("own")).thenReturn("fromMap");
		context.setPropertyValues(map);

		assertEquals("fromMap", context.getProperty("own"));
		context.setProperty("own", "new");

		verify(map).put("own", "new");
	}

	@Test
	public void shouldOnlyAllowSettingTheMapOnce()
	{
		context.setPropertyValues(mock(ChangeAwareMap.class));

		assertThrows(RuntimeException.class, () -> context.setPropertyValues(mock(ChangeAwareMap.class)));
	}

	@Test
	public void shouldGiveRawValueOfMapOrDefault()
	{
		BaseWebObject underlying = mock(BaseWebObject.class);
		when(parent.getUnderlyingWebObject()).thenReturn(underlying);
		when(underlying.getDefaultFromPD(ownPd)).thenReturn("default");
		assertEquals("default", context.getRawPropertyValue("own")); // no map at all

		context.setProperty("own", "tmp");
		assertEquals("default", context.getRawPropertyValue("own")); // temporary map is not wrap aware, so it is only logged

		ChangeAwareMap map = mock(ChangeAwareMap.class);
		Map<String, Object> base = new HashMap<>();
		base.put("own", "raw");
		when(map.getBaseMap()).thenReturn(base);
		context.setPropertyValues(map);
		assertEquals("raw", context.getRawPropertyValue("own"));

		base.clear();
		assertEquals("default", context.getRawPropertyValue("own"));
	}

	@Test
	public void shouldFindUnderlyingWebObjectThroughParents()
	{
		BaseWebObject object = mock(BaseWebObject.class);
		assertSame(object, new CustomObjectContext<>(definition, object).getUnderlyingWebObject());

		when(parent.getUnderlyingWebObject()).thenReturn(object);
		assertSame(object, context.getUnderlyingWebObject());
		assertSame(parent, context.getParentContext());

		assertNull(new CustomObjectContext<>(definition, null).getUnderlyingWebObject());
	}

	@Test
	public void shouldCombinePropertiesOfObjectAndParent()
	{
		PropertyDescription parentPd = new PropertyDescriptionBuilder().withName("p").withType(StringPropertyType.INSTANCE).build();
		when(parent.getProperties(StringPropertyType.INSTANCE)).thenReturn(List.of(parentPd));

		assertEquals(List.of(ownPd, parentPd), List.copyOf(context.getProperties(StringPropertyType.INSTANCE)));
	}

	@Test
	public void shouldRegisterListenersAtTheRightPlace()
	{
		PropertyChangeListener forAll = mock(PropertyChangeListener.class);
		PropertyChangeListener forOwn = mock(PropertyChangeListener.class);
		PropertyChangeListener forOther = mock(PropertyChangeListener.class);

		context.addPropertyChangeListener(null, forAll);
		context.addPropertyChangeListener("own", forOwn);
		context.addPropertyChangeListener("other", forOther);

		verify(parent).addPropertyChangeListener(null, forAll);
		verify(parent).addPropertyChangeListener("other", forOther);
		verify(parent, never()).addPropertyChangeListener("own", forOwn);

		context.triggerPropertyChange("own", "a", "b");
		context.triggerPropertyChange("unrelated", "a", "b");

		verify(forAll, org.mockito.Mockito.times(2)).propertyChange(any()); // every property of the object
		verify(forOwn).propertyChange(any());
		verify(forOther, never()).propertyChange(any());
	}

	@Test
	public void shouldUnregisterListeners()
	{
		PropertyChangeListener forAll = mock(PropertyChangeListener.class);
		PropertyChangeListener forOwn = mock(PropertyChangeListener.class);
		PropertyChangeListener forOther = mock(PropertyChangeListener.class);
		context.removePropertyChangeListener(null, forAll); // nothing registered yet: no failure
		context.removePropertyChangeListener("own", forOwn);
		context.addPropertyChangeListener(null, forAll);
		context.addPropertyChangeListener("own", forOwn);

		context.removePropertyChangeListener(null, forAll);
		context.removePropertyChangeListener("own", forOwn);
		context.removePropertyChangeListener("other", forOther);
		context.triggerPropertyChange("own", "a", "b");

		verify(forAll, never()).propertyChange(any());
		verify(forOwn, never()).propertyChange(any());
		verify(parent).removePropertyChangeListener("other", forOther);
		verify(parent, org.mockito.Mockito.times(2)).removePropertyChangeListener(null, forAll);
	}

	@Test
	public void shouldNotFireWithoutListenersAndAfterDispose()
	{
		context.triggerPropertyChange("own", "a", "b"); // no support yet: ignored
		PropertyChangeListener listener = mock(PropertyChangeListener.class);
		context.addPropertyChangeListener("own", listener);

		context.dispose();
		context.triggerPropertyChange("own", "a", "b");

		verify(listener, never()).propertyChange(any());
		assertFalse(context.toString().isEmpty());
		assertTrue(context.toString().startsWith("Custom object web object extension ("));
	}
}
