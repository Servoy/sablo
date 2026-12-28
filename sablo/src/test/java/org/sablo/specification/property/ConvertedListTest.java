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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ConvertedList#listIterator()} and {@link ConvertedList#listIterator(int)}.
 */
@SuppressWarnings("nls")
public class ConvertedListTest
{
	/** Indexes that were given to convertFromBase, in call order. */
	private List<Integer> fromBaseIndexes;
	private List<Integer> toBaseIndexes;
	private List<Integer> base;
	private ConvertedList<String, Integer> list;

	@BeforeEach
	public void setUp()
	{
		fromBaseIndexes = new ArrayList<>();
		toBaseIndexes = new ArrayList<>();
		base = new ArrayList<>(List.of(10, 20, 30));
		list = new ConvertedList<String, Integer>(base)
		{
			@Override
			protected String convertFromBase(int index, Integer value)
			{
				fromBaseIndexes.add(index);
				return "v" + value;
			}

			@Override
			protected Integer convertToBase(int index, String value)
			{
				toBaseIndexes.add(index);
				return Integer.valueOf(value.substring(1));
			}
		};
	}

	@Test
	public void shouldNeverReturnNull()
	{
		assertNotNull(list.listIterator());
		assertNotNull(list.listIterator(2));
	}

	@Test
	public void shouldIterateForwardWithConvertedElementsAndRealIndexes()
	{
		ListIterator<String> it = list.listIterator();
		List<String> seen = new ArrayList<>();
		while (it.hasNext())
			seen.add(it.next());

		assertEquals(List.of("v10", "v20", "v30"), seen);
		assertEquals(List.of(0, 1, 2), fromBaseIndexes);
	}

	@Test
	public void shouldStartAtGivenIndex()
	{
		ListIterator<String> it = list.listIterator(1);

		assertEquals(1, it.nextIndex());
		assertEquals(0, it.previousIndex());
		assertEquals("v20", it.next());
		assertEquals(List.of(1), fromBaseIndexes); // the converter gets the real index, not 0
		assertEquals("v30", it.next());
		assertFalse(it.hasNext());
	}

	@Test
	public void shouldGoBackwards()
	{
		ListIterator<String> it = list.listIterator(3);

		assertFalse(it.hasNext());
		assertTrue(it.hasPrevious());
		assertEquals("v30", it.previous());
		assertEquals("v20", it.previous());
		assertEquals(1, it.nextIndex());
	}

	@Test
	public void shouldWriteConvertedValueToBaseOnSet()
	{
		ListIterator<String> it = list.listIterator(1);
		it.next();

		it.set("v99");

		assertEquals(List.of(10, 99, 30), base);
		assertEquals(List.of(1), toBaseIndexes);
	}

	@Test
	public void shouldRemoveFromBase()
	{
		ListIterator<String> it = list.listIterator();
		it.next();
		it.next();

		it.remove();

		assertEquals(List.of(10, 30), base);
	}

	@Test
	public void shouldAddConvertedValueToBase()
	{
		ListIterator<String> it = list.listIterator(1);

		it.add("v15");

		assertEquals(List.of(10, 15, 20, 30), base);
	}

	@Test
	public void shouldThrowForIndexBeyondSize()
	{
		assertThrows(IndexOutOfBoundsException.class, () -> list.listIterator(4));
		assertThrows(IndexOutOfBoundsException.class, () -> list.listIterator(-1));
	}
}
