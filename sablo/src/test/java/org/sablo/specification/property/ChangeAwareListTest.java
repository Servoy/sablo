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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;

import org.junit.jupiter.api.Test;
import org.sablo.IChangeListener;
import org.sablo.IWebObjectContext;

/**
 * Unit tests for {@link ChangeAwareList}: the list operations, the changes they register, and attaching/detaching of smart values.
 */
@SuppressWarnings({ "nls", "deprecation" })
public class ChangeAwareListTest
{
	private static ChangeAwareList<String, String> listOf(String... values)
	{
		return new ChangeAwareList<>(new ArrayList<>(List.of(values)));
	}

	private static ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> smartListOf(ISmartPropertyValue... values)
	{
		return new ChangeAwareList<>(new ArrayList<>(List.of(values)));
	}

	private static boolean hasGranularChanges(ChangeAwareList< ? , ? > list)
	{
		return list.getChanges().getGranularUpdatesKeeper().hasChanges();
	}

	private static int operations(ChangeAwareList< ? , ? > list)
	{
		return list.getChanges().getGranularUpdatesKeeper().getEquivalentSequenceOfOperations().length;
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// plain list behavior

	@Test
	public void shouldDelegateReadOperationsToTheBaseList()
	{
		ChangeAwareList<String, String> list = listOf("a", "b", "a");

		assertEquals(3, list.size());
		assertFalse(list.isEmpty());
		assertTrue(list.contains("b"));
		assertTrue(list.containsAll(List.of("a", "b")));
		assertFalse(list.containsAll(List.of("a", "z")));
		assertEquals(0, list.indexOf("a"));
		assertEquals(2, list.lastIndexOf("a"));
		assertEquals("b", list.get(1));
		assertEquals(List.of("b", "a"), list.subList(1, 3));
		assertEquals(3, list.toArray().length);
		assertEquals(3, list.toArray(new String[0]).length);
		assertEquals("#CAL# [a, b, a]", list.toString());
		assertEquals(List.of("a", "b", "a"), list.getBaseList());
		assertTrue(listOf().isEmpty());
	}

	@Test
	public void shouldNotHaveChangesInitially()
	{
		ChangeAwareList<String, String> list = listOf("a", "b");

		assertFalse(hasGranularChanges(list));
		assertFalse(list.getChanges().mustSendAll());
		assertSame(list.getChanges(), list.getChangeSetter());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// changes

	@Test
	public void shouldRegisterChangesAndTellTheMonitorOnlyForTheFirstOne()
	{
		ChangeAwareList<String, String> list = listOf("a");
		IChangeListener monitor = mock(IChangeListener.class);
		list.attachToBaseObject(monitor, mock(IWebObjectContext.class));

		list.add("b");
		list.add("c");
		list.set(0, "z");
		list.remove(1);

		assertEquals(List.of("z", "c"), list.getBaseList());
		assertTrue(hasGranularChanges(list));
		assertFalse(list.getChanges().mustSendAll());
		verify(monitor, times(1)).valueChanged(); // the others were already changed
	}

	@Test
	public void shouldNotRegisterChangeWhenSetGivesTheSameInstance()
	{
		String same = "same";
		ChangeAwareList<String, String> list = listOf(same);

		list.set(0, same);

		assertFalse(hasGranularChanges(list));
	}

	@Test
	public void shouldRegisterChangesOfAllKindsOfModifications()
	{
		ChangeAwareList<String, String> list = listOf("a", "b", "c", "d");

		list.add(1, "x");
		assertEquals(List.of("a", "x", "b", "c", "d"), list.getBaseList());
		assertTrue(list.remove("c"));
		assertFalse(list.remove("not there"));
		assertTrue(list.addAll(List.of("e", "f")));
		assertFalse(list.addAll(List.of()));
		assertTrue(list.addAll(1, List.of("g", "h")));
		assertFalse(list.addAll(1, List.of()));

		assertEquals(List.of("a", "g", "h", "x", "b", "d", "e", "f"), list.getBaseList());
		assertTrue(hasGranularChanges(list));
		assertTrue(operations(list) > 0);
	}

	@Test
	public void shouldRetainOnlyGivenElements()
	{
		ChangeAwareList<String, String> list = listOf("a", "b", "c", "d");

		assertTrue(list.retainAll(List.of("b", "d")));
		assertFalse(list.retainAll(List.of("b", "d")));

		assertEquals(List.of("b", "d"), list.getBaseList());
		assertTrue(hasGranularChanges(list));
	}

	@Test
	public void shouldRemoveAllGivenElements()
	{
		ChangeAwareList<String, String> list = listOf("a", "b", "c", "d");

		assertTrue(list.removeAll(List.of("a", "b", "c")));
		assertFalse(list.removeAll(List.of("x")));

		assertEquals(List.of("d"), list.getBaseList()); // all of them, not only the first one that is found
	}

	@Test
	public void shouldSendEverythingAfterClear()
	{
		ChangeAwareList<String, String> list = listOf("a", "b");

		list.clear();

		assertTrue(list.isEmpty());
		assertTrue(list.getChanges().mustSendAll());
	}

	@Test
	public void shouldNotMarkAllChangedWhenClearingEmptyList()
	{
		ChangeAwareList<String, String> list = listOf();

		list.clear();

		assertFalse(list.getChanges().mustSendAll());
	}

	@Test
	public void shouldMarkSpecificChangesThroughTheChangeSetter()
	{
		ChangeAwareList<String, String> list = listOf("a", "b");

		list.getChangeSetter().markElementChangedByRef(1);
		assertTrue(hasGranularChanges(list));

		list.getChangeSetter().markAllChanged();
		assertTrue(list.getChanges().mustSendAll());
	}

	@Test
	public void shouldSetInWrappedBaseListAndOnlyMarkWhenAsked()
	{
		ChangeAwareList<String, String> list = listOf("a", "b");

		assertEquals("a", list.setInWrappedBaseList(0, "z", false));
		assertFalse(hasGranularChanges(list));
		assertEquals("z", list.setInWrappedBaseList(0, "y", true));
		assertTrue(hasGranularChanges(list));
		assertEquals("y", list.setInWrappedBaseList(0, "y", true)); // the same instance again

		assertEquals(List.of("y", "b"), list.getBaseList());
	}

	@Test
	public void shouldStartNewChangesWhileOldOnesAreBeingHandled()
	{
		ChangeAwareList<String, String> list = listOf("a", "b");
		list.add("c");

		ChangeAwareList<String, String>.Changes handled = list.getChangesImmutableAndPrepareForReset();
		list.add("d"); // while the first changes are read, so these end up in a new changes object

		assertTrue(handled.getGranularUpdatesKeeper().hasChanges());
		assertTrue(hasGranularChanges(list));
		handled.doneHandling();
		assertFalse(handled.getGranularUpdatesKeeper().hasChanges());
		assertTrue(hasGranularChanges(list)); // the new one is not touched by that
	}

	@Test
	public void shouldIncreaseContentVersion()
	{
		ChangeAwareList<String, String> list = new ChangeAwareList<>(new ArrayList<>(), 5);

		assertEquals(5, list.getListContentVersion());
		assertEquals(6, list.increaseContentVersion());
		assertEquals(6, list.getListContentVersion());
	}

	@Test
	public void shouldSendEverythingOnlyOnceWhenClientIsOutOfSync()
	{
		ChangeAwareList<String, String> list = listOf("a");

		list.resetDueToOutOfSyncIfNeeded(1);
		assertTrue(list.getChanges().mustSendAll());
		list.getChangesImmutableAndPrepareForReset().doneHandling();
		assertFalse(list.getChanges().mustSendAll());

		list.resetDueToOutOfSyncIfNeeded(1); // an update for a version that was already corrected
		assertFalse(list.getChanges().mustSendAll());

		list.resetDueToOutOfSyncIfNeeded(5); // a newer client version is corrected again
		assertTrue(list.getChanges().mustSendAll());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// iterators

	@Test
	public void shouldRegisterRemovalThroughIterator()
	{
		ChangeAwareList<String, String> list = listOf("a", "b", "c");

		java.util.Iterator<String> it = list.iterator();
		assertEquals("a", it.next());
		it.remove();

		assertEquals(List.of("b", "c"), list.getBaseList());
		assertTrue(hasGranularChanges(list));
		assertTrue(it.hasNext());
		assertEquals("b", it.next());
	}

	@Test
	public void shouldRegisterChangesThroughListIterator()
	{
		ChangeAwareList<String, String> list = listOf("a", "b", "c");

		ListIterator<String> it = list.listIterator();
		assertFalse(it.hasPrevious());
		assertEquals(0, it.nextIndex());
		assertEquals("a", it.next());
		assertEquals(0, it.previousIndex());
		it.add("new");
		assertEquals("b", it.next());
		assertEquals("b", it.previous());
		it.set("B"); // set and remove work on the element that previous() returned (index = previousIndex() + 1)
		assertEquals("B", it.next());
		assertEquals("B", it.previous());
		it.remove(); // not the last element: remove() reads the list after removing
		assertTrue(it.hasNext());

		assertEquals(List.of("a", "new", "c"), list.getBaseList());
		assertTrue(hasGranularChanges(list));
		assertEquals("new", list.listIterator(1).next());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// smart values

	@Test
	public void shouldAttachSmartValuesAndDetachThemWhenTheListIsDetached()
	{
		ISmartPropertyValue first = mock(ISmartPropertyValue.class);
		ISmartPropertyValue second = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(first, second);
		IWebObjectContext context = mock(IWebObjectContext.class);

		list.attachToBaseObject(mock(IChangeListener.class), context);

		verify(first).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(context));
		verify(second).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(context));

		list.detach();
		list.detach(); // already detached: nothing happens again

		verify(first, times(1)).detach();
		verify(second, times(1)).detach();
	}

	@Test
	public void shouldTellChangeMonitorWhenAttachedListAlreadyHasChanges()
	{
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(mock(ISmartPropertyValue.class));
		list.add(mock(ISmartPropertyValue.class));
		IChangeListener monitor = mock(IChangeListener.class);

		list.attachToBaseObject(monitor, mock(IWebObjectContext.class));

		verify(monitor).valueChanged();
	}

	@Test
	public void shouldAttachAddedAndDetachRemovedSmartValues()
	{
		ISmartPropertyValue first = mock(ISmartPropertyValue.class);
		ISmartPropertyValue added = mock(ISmartPropertyValue.class);
		ISmartPropertyValue inserted = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(first);
		list.attachToBaseObject(mock(IChangeListener.class), mock(IWebObjectContext.class));

		list.add(added);
		list.add(0, inserted);
		verify(added).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		verify(inserted).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

		list.remove(added);
		verify(added).detach();
		list.remove(0);
		verify(inserted).detach();
		verify(first, never()).detach();
	}

	@Test
	public void shouldDetachReplacedSmartValueAndAttachTheNewOne()
	{
		ISmartPropertyValue old = mock(ISmartPropertyValue.class);
		ISmartPropertyValue replacement = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(old);
		list.attachToBaseObject(mock(IChangeListener.class), mock(IWebObjectContext.class));

		list.set(0, replacement);

		verify(old).detach();
		verify(replacement).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}

	@Test
	public void shouldReportContentChangeOfSmartValueAsGranularChange()
	{
		ISmartPropertyValue value = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(value);
		IChangeListener monitor = mock(IChangeListener.class);
		list.attachToBaseObject(monitor, mock(IWebObjectContext.class));
		org.mockito.ArgumentCaptor<IChangeListener> handler = org.mockito.ArgumentCaptor.forClass(IChangeListener.class);
		verify(value).attachToBaseObject(handler.capture(), org.mockito.ArgumentMatchers.any());

		handler.getValue().valueChanged();

		assertTrue(hasGranularChanges(list));
		verify(monitor).valueChanged();
	}

	@Test
	public void shouldKeepAttachedValueThatIsMovedWithinTheList()
	{
		ISmartPropertyValue value = mock(ISmartPropertyValue.class);
		ISmartPropertyValue other = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(value, other);
		list.attachToBaseObject(mock(IChangeListener.class), mock(IWebObjectContext.class));

		list.add(0, value); // the same instance is added again (like a splice does): not attached a second time
		list.remove(2); // and removing the old position is not a detach, as it is still in the list

		verify(value, times(1)).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		verify(value, never()).detach();
	}

	@Test
	public void shouldIgnoreChangesFromDetachedSmartValue()
	{
		ISmartPropertyValue value = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf(value);
		list.attachToBaseObject(mock(IChangeListener.class), mock(IWebObjectContext.class));
		org.mockito.ArgumentCaptor<IChangeListener> handler = org.mockito.ArgumentCaptor.forClass(IChangeListener.class);
		verify(value).attachToBaseObject(handler.capture(), org.mockito.ArgumentMatchers.any());

		list.remove(0);
		list.getChangesImmutableAndPrepareForReset().doneHandling();
		handler.getValue().valueChanged(); // the listener was disabled when the value was removed

		assertFalse(hasGranularChanges(list));
		verify(value, atLeastOnce()).detach();
	}

	@Test
	public void shouldNotAttachWhenListIsNotAttachedToAnObject()
	{
		ISmartPropertyValue value = mock(ISmartPropertyValue.class);
		ChangeAwareList<ISmartPropertyValue, ISmartPropertyValue> list = smartListOf();

		list.add(value);
		list.remove(0);

		verify(value, never()).attachToBaseObject(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		verify(value, never()).detach();
		assertNull(list.getChanges() == null ? "x" : null);
	}

	@Test
	public void shouldBeAbleToSetAttachHandlerOnAttachAwareBaseList()
	{
		ChangeAwareList.IAttachAware<String>[] holder = new ChangeAwareList.IAttachAware[1];
		class AwareList extends ArrayList<String> implements ChangeAwareList.IAttachAware<String>
		{
			private static final long serialVersionUID = 1L;
			ChangeAwareList.IAttachHandler<String> handler;

			@Override
			public void setAttachHandler(ChangeAwareList.IAttachHandler<String> attachHandler)
			{
				this.handler = attachHandler;
			}
		}
		AwareList base = new AwareList();
		holder[0] = base;

		new ChangeAwareList<String, String>(base);

		assertTrue(base.handler != null);
		base.handler.attachToBaseObjectIfNeeded(0, "x"); // not attached to an object: ignored
		base.handler.detachFromBaseObjectIfNeeded(0, "x");
	}
}
