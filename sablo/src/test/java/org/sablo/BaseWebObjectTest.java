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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONObject;
import org.json.JSONStringer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sablo.specification.PropertyDescription;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.WebObjectSpecification;
import org.sablo.specification.property.ISmartPropertyValue;
import org.sablo.specification.property.types.ObjectPropertyType;
import org.sablo.specification.property.types.StringPropertyType;
import org.sablo.websocket.TypedData;
import org.sablo.websocket.TypedDataWithChangeInfo;
import org.sablo.websocket.utils.JSONUtils.ChangesToJSONConverter;
import org.sablo.websocket.utils.JSONUtils.FullValueToJSONConverter;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;

/**
 * Unit tests for {@link BaseWebObject}: properties and their defaults (also nested ones), change tracking, visibility and protection, events, listeners,
 * smart property values and writing changes to JSON. No spec providers or windows are needed: the object is created straight from a parsed specification.
 */
@SuppressWarnings("nls")
public class BaseWebObjectTest
{
	private static final String SPEC = """
		{"name":"comp","model":{
		  "text":"string",
		  "count":{"type":"int","pushToServer":"allow","default":5},
		  "obj":"object",
		  "visible":"visible",
		  "enabled":"enabled",
		  "prot":"protected",
		  "guarded":{"type":"string","pushToServer":"allow"},
		  "guardedAllowed":{"type":"string","pushToServer":"allow","tags":{"allowaccess":"prot"}}},
		 "handlers":{"onClick":{},"onAllowed":{"allowaccess":"prot"},"onSecret":{"private":true}}}
		""";

	private WebObjectSpecification spec;
	private TestObject object;

	private static class TestObject extends BaseWebObject
	{
		TestObject(WebObjectSpecification specification, boolean waitForPropertyInitBeforeAttach)
		{
			super("myObject", specification, waitForPropertyInitBeforeAttach);
		}
	}

	@BeforeEach
	public void setUp()
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		spec = WebObjectSpecification.parseSpec(SPEC, "pkg", reader, null);
		object = new TestObject(spec, false);
	}

	private static ISmartPropertyValue smartValue()
	{
		return mock(ISmartPropertyValue.class);
	}

	private static IChangeListener attachedChangeMonitor(ISmartPropertyValue smart)
	{
		ArgumentCaptor<IChangeListener> captor = ArgumentCaptor.forClass(IChangeListener.class);
		verify(smart).attachToBaseObject(captor.capture(), any());
		return captor.getValue();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// basics

	@Test
	public void shouldNotWorkWithoutSpecification()
	{
		assertThrows(IllegalStateException.class, () -> new TestObject(null, false));
	}

	@Test
	public void shouldKnowItsNameSpecificationAndContext()
	{
		assertEquals("myObject", object.getName());
		assertSame(spec, object.getSpecification());
		assertSame(object, object.getUnderlyingWebObject());
		assertSame(object, object.getParentContext());
		assertEquals("myObject(comp - " + TestObject.class.getCanonicalName() + ")", object.toString());
		assertNotNull(object.getPropertyDescription("text"));
		assertNull(object.getPropertyDescription("nope"));
		assertEquals(List.of("text"), object.getProperties(StringPropertyType.INSTANCE).stream().map(PropertyDescription::getName).filter("text"::equals).toList());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// properties and defaults

	@Test
	public void shouldFallBackToSpecDefaultAndTypeDefault()
	{
		assertEquals(5, ((Number)object.getProperty("count")).intValue()); // 'default' in the spec
		assertNull(object.getProperty("text")); // string type has no default
		assertNull(object.getProperty("visible")); // the visible type has no default: an unset value counts as visible (see isVisible())
		assertEquals(Boolean.TRUE, object.getProperty("enabled"));
		assertEquals(Boolean.FALSE, object.getProperty("prot"));
		assertNull(object.getProperty("unknown"));
		assertEquals(5, ((Number)object.getDefaultFromPD(spec.getProperty("count"))).intValue());
		assertEquals(Boolean.TRUE, object.getDefaultFromPD(spec.getProperty("enabled")));
		assertNull(object.getDefaultFromPD(spec.getProperty("visible")));
	}

	@Test
	public void shouldSetAndGetProperties()
	{
		assertTrue(object.setProperty("text", "hello"));

		assertEquals("hello", object.getProperty("text"));
		assertEquals("hello", object.getRawPropertyValue("text"));
		assertFalse(object.setProperty("text", "hello")); // same value: nothing changed
		assertTrue(object.setProperty("text", "other"));
		assertTrue(object.setProperty("text", null));
		assertNull(object.getProperty("text"));
	}

	@Test
	public void shouldAcceptPropertiesThatAreNotInTheSpec()
	{
		assertTrue(object.setProperty("undeclared", "x"));

		assertEquals("x", object.getProperty("undeclared"));
	}

	@Test
	public void shouldKeepDefaultsApartFromSetProperties()
	{
		object.setDefaultProperty("text", "default text");

		assertEquals("default text", object.getProperty("text"));
		assertTrue(object.getProperties().content.isEmpty()); // defaults are not sent to the browser
		assertEquals(Set.of("text"), object.getAllPropertyNames(true));
		assertTrue(object.getAllPropertyNames(false).isEmpty());

		object.setProperty("text", "set text");

		assertEquals("set text", object.getProperty("text"));
		assertEquals(Set.of("text"), object.getAllPropertyNames(false));
	}

	@Test
	public void shouldGiveAllPropertiesWithTheirTypes()
	{
		assertTrue(object.getProperties().content.isEmpty());
		assertNull(object.getProperties().contentType);
		object.setProperty("text", "x");
		object.setProperty("undeclared", "y");

		TypedData<Map<String, Object>> properties = object.getProperties();

		assertEquals(Set.of("text", "undeclared"), properties.content.keySet());
		assertNotNull(properties.contentType.getProperty("text"));
		assertNull(properties.contentType.getProperty("undeclared")); // not in the spec, so no type
		assertThrows(UnsupportedOperationException.class, () -> properties.content.clear());
	}

	@Test
	public void shouldSetAndGetNestedProperties()
	{
		assertTrue(object.setProperty("obj.name", "a"));
		assertEquals("a", object.getProperty("obj.name"));
		assertTrue(object.getProperty("obj") instanceof Map);
		assertFalse(object.setProperty("obj.name", "a"));
		assertTrue(object.setProperty("obj.name", "b"));
		assertEquals("b", object.getProperty("obj.name"));
		assertTrue(object.setProperty("obj.deeper.name", "c")); // intermediate maps are created
		assertEquals("c", object.getProperty("obj.deeper.name"));
		assertNull(object.getProperty("obj.missing"));
	}

	@Test
	public void shouldReadIndexedValuesOfListsAndNestedLists()
	{
		object.setProperty("obj", new ArrayList<>(List.of("a", "b")));
		assertEquals("b", object.getRawPropertyValue("obj[1]"));

		object.setProperty("obj", new java.util.HashMap<>(Map.of("arr", List.of("x", "y"))));
		assertEquals("y", object.getRawPropertyValue("obj.arr[1]"));
		assertEquals(List.of("x", "y"), object.getRawPropertyValue("obj.arr.nothing")); // a path through a list that is not a map keeps the value of the list
	}

	@Test
	public void shouldReturnNullForIndexOnAValueThatIsNoList()
	{
		object.setProperty("text", "x");
		object.setProperty("obj", new java.util.HashMap<>(Map.of("notAList", "x")));

		assertNull(object.getRawPropertyValue("text[0]")); // only logged
		assertNull(object.getRawPropertyValue("obj.notAList[0]"));
	}

	@Test
	public void shouldReturnNullForMalformedOrOutOfRangeIndexInFirstSegment()
	{
		object.setProperty("obj", new ArrayList<>(List.of("a", "b")));

		assertEquals("a", object.getRawPropertyValue("obj[0]"));
		assertNull(object.getRawPropertyValue("obj[x]"));
		assertNull(object.getRawPropertyValue("obj[]"));
		assertNull(object.getRawPropertyValue("obj[-1]"));
		assertNull(object.getRawPropertyValue("obj[2]"));
		assertNull(object.getRawPropertyValue("obj[5]"));
	}

	@Test
	public void shouldReturnNullForMalformedOrOutOfRangeIndexInNestedSegment()
	{
		object.setProperty("obj", new java.util.HashMap<>(Map.of("arr", new ArrayList<>(List.of("x", "y")))));

		assertEquals("x", object.getRawPropertyValue("obj.arr[0]"));
		assertNull(object.getRawPropertyValue("obj.arr[9]"));
		assertNull(object.getRawPropertyValue("obj.arr[2]"));
		assertNull(object.getRawPropertyValue("obj.arr[x]"));
		assertNull(object.getRawPropertyValue("obj.arr[-1]"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// changes

	@Test
	public void shouldTrackChangesAndGiveThemOnce()
	{
		assertFalse(object.hasChanges());
		assertTrue(object.getAndClearChanges().content.isEmpty());

		object.setProperty("text", "x");
		object.setProperty("count", Integer.valueOf(7));

		assertTrue(object.hasChanges());
		TypedDataWithChangeInfo changes = object.getAndClearChanges();
		assertEquals(Set.of("text", "count"), changes.content.keySet());
		assertEquals("x", changes.content.get("text"));
		assertTrue(changes.hasFullyChanged("text"));
		assertFalse(changes.hasOnlyContentUpdate("text"));
		assertNotNull(changes.contentType.getProperty("text"));
		assertFalse(object.hasChanges());
		assertTrue(object.getAndClearChanges().content.isEmpty());
	}

	@Test
	public void shouldTellContentChangesApartFromChangesByReference()
	{
		object.setProperty("obj", "x");
		object.clearChanges();
		assertFalse(object.hasChanges());

		assertTrue(object.markPropertyContentsUpdated("obj"));
		assertFalse(object.markPropertyContentsUpdated("obj")); // already marked

		TypedDataWithChangeInfo changes = object.getAndClearChanges();
		assertTrue(changes.hasOnlyContentUpdate("obj"));
		assertFalse(changes.hasFullyChanged("obj"));
	}

	@Test
	public void shouldSendWholeValueWhenBothKindsOfChangeHappen()
	{
		object.setProperty("obj", "x");
		object.clearChanges();
		object.markPropertyContentsUpdated("obj");

		assertTrue(object.markPropertyAsChangedByRef("obj")); // upgrades the content change to a full change
		assertFalse(object.markPropertyAsChangedByRef("obj"));
		assertFalse(object.markPropertyContentsUpdated("obj")); // a full change already includes the content

		TypedDataWithChangeInfo changes = object.getAndClearChanges();
		assertTrue(changes.hasFullyChanged("obj"));
		assertFalse(changes.hasOnlyContentUpdate("obj"));
	}

	@Test
	public void shouldClearChangedStatusOfOneProperty()
	{
		object.setProperty("text", "x");
		object.setProperty("count", Integer.valueOf(7));

		assertTrue(object.clearChangedStatusForProperty("text"));
		assertFalse(object.clearChangedStatusForProperty("text"));
		assertFalse(object.clearChangedStatusForProperty("never-changed"));

		assertEquals(Set.of("count"), object.getAndClearChanges().content.keySet());
	}

	@Test
	public void shouldMoveDefaultValueToPropertiesWhenItIsMarkedAsChanged()
	{
		object.setDefaultProperty("text", "default");
		assertTrue(object.getAllPropertyNames(false).isEmpty());

		object.markPropertyAsChangedByRef("text");

		assertEquals(Set.of("text"), object.getAllPropertyNames(false)); // it will be sent now
		assertEquals("default", object.getAndClearChanges().content.get("text"));
	}

	@Test
	public void shouldTellDirtyPropertyListener()
	{
		IDirtyPropertyListener listener = mock(IDirtyPropertyListener.class);
		object.setDirtyPropertyListener(listener);

		object.setProperty("text", "x");
		verify(listener).propertyFlaggedAsDirty("text", true, false);

		object.clearChangedStatusForProperty("text");
		verify(listener).propertyFlaggedAsDirty("text", false, false);

		object.markPropertyContentsUpdated("obj");
		verify(listener).propertyFlaggedAsDirty("obj", true, true);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// visibility and enabled

	@Test
	public void shouldBeVisibleAndEnabledByDefault()
	{
		assertTrue(object.isVisible());
		assertTrue(object.isVisible("text"));
		assertTrue(object.isEnabled());
		assertTrue(object.isVisibilityProperty("visible"));
		assertFalse(object.isVisibilityProperty("text"));
		assertFalse(object.isVisibilityProperty("unknown"));
	}

	@Test
	public void shouldChangeVisibilityAndEnabled()
	{
		object.setVisible(false);
		object.setEnabled(false);

		assertFalse(object.isVisible());
		assertEquals(Boolean.FALSE, object.getProperty("visible"));
		assertFalse(object.isEnabled());
		assertEquals(Boolean.FALSE, object.getProperty("enabled"));

		object.setVisible(true);
		object.setEnabled(true);

		assertTrue(object.isVisible());
		assertTrue(object.isEnabled());
	}

	@Test
	public void shouldWithholdChangesOfInvisibleObjectUntilItBecomesVisible()
	{
		object.setProperty("text", "x");
		object.setVisible(false);

		assertTrue(object.hasChanges());
		assertEquals(Set.of("visible"), object.getAndClearChanges().content.keySet()); // only the visibility itself is sent
		assertFalse(object.hasChanges()); // 'text' is still changed, but it can't be sent now

		object.setVisible(true);

		assertEquals(Set.of("text", "visible"), object.getAndClearChanges().content.keySet());
	}

	@Test
	public void shouldWorkWithoutVisibleAndEnabledProperties()
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		TestObject plain = new TestObject(WebObjectSpecification.parseSpec("{\"name\":\"plain\",\"model\":{\"text\":\"string\"}}", "pkg", reader, null), false);

		assertTrue(plain.isVisible());
		assertTrue(plain.isEnabled());
		plain.setVisible(false); // only logged: there is no visibility property
		plain.setEnabled(false);
		assertTrue(plain.isVisible());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// changes coming from the browser

	@Test
	public void shouldTakeValuesFromBrowserWhenPushToServerAllows() throws Exception
	{
		object.putBrowserProperty("guarded", "from browser");

		assertEquals("from browser", object.getProperty("guarded"));
		assertEquals(7, ((Number)putAndGet("count", Integer.valueOf(7))).intValue());
		assertFalse(object.hasChanges()); // values from the browser do not need to be sent back
	}

	private Object putAndGet(String name, Object value) throws Exception
	{
		object.putBrowserProperty(name, value);
		return object.getProperty(name);
	}

	@Test
	public void shouldRefuseValuesFromBrowserWhenPushToServerRejects()
	{
		assertThrows(IllegalChangeFromClientException.class, () -> object.putBrowserProperty("text", "x"));
		assertThrows(IllegalChangeFromClientException.class, () -> object.putBrowserProperty("prot", Boolean.TRUE)); // a protecting property can never be changed from the client
		assertNull(object.getProperty("text"));
	}

	@Test
	public void shouldRefuseValuesFromBrowserWhileAProtectingPropertyBlocks()
	{
		object.setProperty("prot", Boolean.TRUE);

		IllegalChangeFromClientException e = assertThrows(IllegalChangeFromClientException.class, () -> object.putBrowserProperty("guarded", "x"));

		assertEquals("prot", e.getBlockedByProperty());
		assertEquals("guarded", e.getBlockedProperty());
		assertEquals("myObject", e.getComponentName());
		assertNull(object.getProperty("guarded"));
	}

	@Test
	public void shouldAllowValuesFromBrowserWhenThePropertyAllowsAccessWhileBlocked() throws Exception
	{
		object.setProperty("prot", Boolean.TRUE);

		object.putBrowserProperty("guardedAllowed", "x");

		assertEquals("x", object.getProperty("guardedAllowed"));
	}

	@Test
	public void shouldRefuseValuesFromBrowserWhenObjectIsInvisible()
	{
		object.setVisible(false);

		assertThrows(IllegalChangeFromClientException.class, () -> object.putBrowserProperty("guarded", "x"));
	}

	@Test
	public void shouldCheckAccessWithoutChangingAnything()
	{
		assertDoesNotThrow(() -> object.checkThatPropertyAllowsUpdateFromClient("guarded"));
		assertThrows(IllegalChangeFromClientException.class, () -> object.checkThatPropertyAllowsUpdateFromClient("text"));
		assertDoesNotThrow(() -> object.checkThatPropertyAllowsUpdateFromClient("not-in-spec")); // converted to null later on, so nothing to protect
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// events

	@Test
	public void shouldExecuteEventHandlerAndReturnItsResultAsJson() throws Exception
	{
		object.addEventHandler("onClick", args -> "result:" + args[0]);

		assertTrue(object.hasEvent("onClick"));
		assertNotNull(object.getEventHandler("onClick"));
		assertTrue(object.executeEvent("onClick", new Object[] { "x" }).toJSONString().contains("result:x"));
	}

	@Test
	public void shouldNotAddHandlerThatIsNotInTheSpec()
	{
		assertThrows(IllegalArgumentException.class, () -> object.addEventHandler("unknown", args -> null));
		assertFalse(object.hasEvent("unknown"));
	}

	@Test
	public void shouldRemoveEventHandlers()
	{
		IEventHandler handler = args -> null;
		object.addEventHandler("onClick", handler);

		assertSame(handler, object.removeEventHandler("onClick"));
		assertFalse(object.hasEvent("onClick"));
		assertNull(object.getEventHandler("onClick"));
		assertNull(object.removeEventHandler("onClick"));
	}

	@Test
	public void shouldIgnoreEventsThatNobodyHandles()
	{
		assertDoesNotThrow(() -> object.executeEvent("onClick", new Object[0])); // in the spec, but no handler was added
		assertDoesNotThrow(() -> object.executeEvent("unknown", new Object[0]));
	}

	@Test
	public void shouldNotLetClientCallPrivateHandlers()
	{
		object.addEventHandler("onSecret", args -> "secret");

		assertThrows(IllegalAccessException.class, () -> object.executeEvent("onSecret", new Object[0]));
	}

	@Test
	public void shouldBlockEventsWhileAProtectingPropertyBlocksUnlessTheHandlerAllowsIt() throws Exception
	{
		object.addEventHandler("onClick", args -> "clicked");
		object.addEventHandler("onAllowed", args -> "allowed");
		object.setProperty("prot", Boolean.TRUE);

		assertThrows(IllegalChangeFromClientException.class, () -> object.executeEvent("onClick", new Object[0]));
		assertThrows(IllegalChangeFromClientException.class, () -> object.executeEvent("unknown", new Object[0]));
		assertTrue(object.executeEvent("onAllowed", new Object[0]).toJSONString().contains("allowed"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// property change listeners

	@Test
	public void shouldTellPropertyChangeListenersOfChangesByReference()
	{
		PropertyChangeListener forCount = mock(PropertyChangeListener.class);
		PropertyChangeListener forAll = mock(PropertyChangeListener.class);
		object.addPropertyChangeListener("count", forCount);
		object.addPropertyChangeListener(null, forAll);

		object.setProperty("count", Integer.valueOf(7));
		object.setProperty("text", "x");

		ArgumentCaptor<PropertyChangeEvent> event = ArgumentCaptor.forClass(PropertyChangeEvent.class);
		verify(forCount, times(1)).propertyChange(event.capture());
		assertEquals("count", event.getValue().getPropertyName());
		assertEquals(5, ((Number)event.getValue().getOldValue()).intValue()); // the default was the old value
		assertEquals(7, ((Number)event.getValue().getNewValue()).intValue());
		verify(forAll, times(2)).propertyChange(any());
	}

	@Test
	public void shouldStopTellingRemovedListeners()
	{
		PropertyChangeListener forCount = mock(PropertyChangeListener.class);
		PropertyChangeListener forAll = mock(PropertyChangeListener.class);
		object.removePropertyChangeListener("count", forCount); // nothing registered yet: ignored
		object.addPropertyChangeListener("count", forCount);
		object.addPropertyChangeListener(null, forAll);

		object.removePropertyChangeListener("count", forCount);
		object.removePropertyChangeListener(null, forAll);
		object.setProperty("count", Integer.valueOf(7));

		verify(forCount, never()).propertyChange(any());
		verify(forAll, never()).propertyChange(any());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// smart property values

	@Test
	public void shouldAttachSmartValueAndLetItReportChanges()
	{
		ISmartPropertyValue smart = smartValue();

		object.setProperty("obj", smart);

		IChangeListener changeMonitor = attachedChangeMonitor(smart);
		assertSame(smart, object.getProperty("obj"));
		object.clearChanges();
		assertFalse(object.hasChanges());

		changeMonitor.valueChanged(); // something inside the value changed

		assertTrue(object.hasChanges());
		assertTrue(object.getAndClearChanges().hasOnlyContentUpdate("obj"));
	}

	@Test
	public void shouldDetachSmartValueWhenItIsReplaced()
	{
		ISmartPropertyValue first = smartValue();
		ISmartPropertyValue second = smartValue();
		object.setProperty("obj", first);

		object.setProperty("obj", second);
		verify(first).detach();
		verify(second, never()).detach();

		object.setProperty("obj", "plain");
		verify(second).detach();
	}

	@Test
	public void shouldTakeSmartDefaultValueOutOfDefaultsWhenItChanges()
	{
		ISmartPropertyValue smart = smartValue();
		object.setDefaultProperty("obj", smart);
		IChangeListener changeMonitor = attachedChangeMonitor(smart);
		assertTrue(object.getAllPropertyNames(false).isEmpty());

		changeMonitor.valueChanged();

		assertEquals(Set.of("obj"), object.getAllPropertyNames(false)); // it is no longer the default, so it will be sent
	}

	@Test
	public void shouldDetachSmartDefaultWhenOtherValueIsSet()
	{
		ISmartPropertyValue smart = smartValue();
		object.setDefaultProperty("obj", smart);

		object.setProperty("obj", "plain");

		verify(smart, times(1)).detach(); // the default is also the old value: it must not be detached a second time
	}

	@Test
	public void shouldDetachSmartDefaultAndOldValueOnceEachWhenTheyDiffer()
	{
		ISmartPropertyValue smartDefault = smartValue();
		ISmartPropertyValue smartSet = smartValue();
		object.setDefaultProperty("obj", smartDefault);
		object.setProperty("obj", smartSet); // old value is the default
		verify(smartDefault, times(1)).detach();

		ISmartPropertyValue replacement = smartValue();
		object.setProperty("obj", replacement);

		verify(smartSet, times(1)).detach();
		verify(smartDefault, times(1)).detach();
	}

	@Test
	public void shouldWaitWithAttachingUntilPropertiesAreInitialized()
	{
		TestObject waiting = new TestObject(spec, true);
		ISmartPropertyValue smart = smartValue();
		PropertyChangeListener listener = mock(PropertyChangeListener.class);
		waiting.addPropertyChangeListener(null, listener);

		waiting.setProperty("obj", smart);
		waiting.setDefaultProperty("text", "d");

		verify(smart, never()).attachToBaseObject(any(), any());
		verify(listener, never()).propertyChange(any());

		waiting.propertiesInitialized();

		verify(smart).attachToBaseObject(any(), eq(waiting));
		verify(listener, times(2)).propertyChange(any()); // for the 2 values that were set before
	}

	@Test
	public void shouldDetachSmartValuesOnDispose()
	{
		ISmartPropertyValue smart = smartValue();
		object.setProperty("obj", smart);
		PropertyChangeListener listener = mock(PropertyChangeListener.class);
		object.addPropertyChangeListener(null, listener);
		object.setDirtyPropertyListener(mock(IDirtyPropertyListener.class));

		object.dispose();

		verify(smart).detach();
		object.setProperty("text", "x");
		verify(listener, never()).propertyChange(any()); // the listeners are gone
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// writing to json

	@Test
	public void shouldWriteOwnChangesAndClearThem() throws Exception
	{
		object.setProperty("text", "x");
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = object.writeOwnChanges(w, null, "comp", ChangesToJSONConverter.INSTANCE);
		w.endObject();

		assertTrue(written);
		JSONAssert.assertEquals("{\"comp\":{\"text\":\"x\"}}", w.toString(), JSONCompareMode.STRICT);
		assertFalse(object.hasChanges());
	}

	@Test
	public void shouldWriteOwnChangesInsideKeyOfParent() throws Exception
	{
		object.setProperty("text", "x");
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = object.writeOwnChanges(w, "forms", "comp", ChangesToJSONConverter.INSTANCE);
		w.endObject(); // the object of the key in the parent stays open for the caller, so that it can add more to it
		w.endObject();

		assertTrue(written);
		JSONAssert.assertEquals("{\"forms\":{\"comp\":{\"text\":\"x\"}}}", w.toString(), JSONCompareMode.STRICT);
	}

	@Test
	public void shouldWriteNothingWhenThereAreNoChanges() throws Exception
	{
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = object.writeOwnChanges(w, "forms", "comp", ChangesToJSONConverter.INSTANCE);
		w.endObject();

		assertFalse(written);
		assertEquals("{}", w.toString());
	}

	@Test
	public void shouldWriteAllPropertiesOfVisibleObject() throws Exception
	{
		object.setProperty("text", "x");
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = object.writeComponentProperties(w, FullValueToJSONConverter.INSTANCE, "model");
		w.endObject();

		assertTrue(written);
		JSONAssert.assertEquals("{\"model\":{\"text\":\"x\"}}", w.toString(), JSONCompareMode.STRICT);
		assertFalse(object.hasChanges()); // everything was written
	}

	@Test
	public void shouldWriteNothingWhenObjectHasNoProperties() throws Exception
	{
		JSONStringer w = new JSONStringer();

		w.object();
		boolean written = object.writeComponentProperties(w, FullValueToJSONConverter.INSTANCE, "model");
		w.endObject();

		assertFalse(written);
		assertEquals("{}", w.toString());
	}

	@Test
	public void shouldOnlyWriteVisibilityOfInvisibleObjectAndKeepTheRestForLater() throws Exception
	{
		object.setProperty("text", "x");
		object.setVisible(false);
		JSONStringer w = new JSONStringer();

		w.object();
		object.writeComponentProperties(w, FullValueToJSONConverter.INSTANCE, "model");
		w.endObject();

		JSONAssert.assertEquals("{\"model\":{\"visible\":false}}", w.toString(), JSONCompareMode.STRICT);
		object.setVisible(true);
		assertTrue(object.getAndClearChanges().content.containsKey("text")); // 'text' was marked as changed, to be sent once visible
	}

	@Test
	public void shouldNotWriteServerOnlyProperties() throws Exception
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		TestObject withServerOnly = new TestObject(WebObjectSpecification.parseSpec(
			"{\"name\":\"c\",\"model\":{\"text\":\"string\",\"secret\":{\"type\":\"string\",\"tags\":{\"serveronly\":true}}}}", "pkg", reader, null), false);
		withServerOnly.setProperty("text", "x");
		withServerOnly.setProperty("secret", "hidden");
		JSONStringer w = new JSONStringer();

		w.object();
		withServerOnly.writeOwnChanges(w, null, "c", ChangesToJSONConverter.INSTANCE);
		w.endObject();

		JSONAssert.assertEquals("{\"c\":{\"text\":\"x\"}}", w.toString(), JSONCompareMode.STRICT);
		assertEquals("hidden", withServerOnly.getProperty("secret")); // the server still has it
	}

	@Test
	public void shouldBeUsableAsObjectTypeConfigurationHolder()
	{
		assertSame(ObjectPropertyType.INSTANCE, spec.getProperty("obj").getType());
		assertEquals("string", new JSONObject("{\"a\":\"string\"}").getString("a"));
	}
}
