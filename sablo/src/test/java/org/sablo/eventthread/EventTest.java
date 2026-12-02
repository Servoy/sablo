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

package org.sablo.eventthread;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.CancellationException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.sablo.websocket.CurrentWindow;
import org.sablo.websocket.IWebsocketSession;
import org.sablo.websocket.IWindow;
import org.sablo.websocket.WebsocketSessionKey;

/**
 * Unit tests for {@link Event}: which window it runs for, how the session is notified, and how exceptions are recorded.
 */
@SuppressWarnings("nls")
public class EventTest
{
	private final IWebsocketSession session = mock(IWebsocketSession.class);
	private final IWindow window = mock(IWindow.class);

	@BeforeEach
	public void setUp()
	{
		when(session.getSessionKey()).thenReturn(new WebsocketSessionKey("http-session", 1));
		when(window.getSession()).thenReturn(session);
	}

	@AfterEach
	public void tearDown()
	{
		CurrentWindow.set(null);
	}

	private Event createEventInWindow(Runnable runnable)
	{
		AtomicReference<Event> event = new AtomicReference<>();
		CurrentWindow.runForWindow(window, () -> event.set(new Event(session, runnable, IEventDispatcher.EVENT_LEVEL_DEFAULT, null)));
		return event.get();
	}

	@Test
	public void shouldTargetAllWindowsOfTheSessionWhenCreatedOutsideAWindow()
	{
		Event event = new Event(session, null, IEventDispatcher.EVENT_LEVEL_DEFAULT, null);

		assertInstanceOf(WebsocketSessionWindows.class, event.getWindow());
		assertSame(session, event.getWindow().getSession());
	}

	@Test
	public void shouldRememberTheWindowItWasCreatedIn()
	{
		Event event = createEventInWindow(null);

		assertSame(window, event.getWindow());
	}

	@Test
	public void shouldExposeLevelAndTriggeringEvent()
	{
		Event trigger = new Event(session, null, 0, null);

		Event event = new Event(session, null, 42, trigger);

		assertEquals(42, event.getEventLevel());
		assertSame(trigger, event.getTriggeringEvent());
		assertNull(trigger.getTriggeringEvent());
	}

	@Test
	public void shouldRunRunnableWithItsWindowAsCurrentWindowAndRestoreThePreviousOne()
	{
		AtomicReference<IWindow> seenInRunnable = new AtomicReference<>();
		Event event = createEventInWindow(() -> seenInRunnable.set(CurrentWindow.safeGet()));
		IWindow previous = mock(IWindow.class);
		when(previous.getSession()).thenReturn(session);
		CurrentWindow.set(previous);

		event.execute();

		assertSame(window, seenInRunnable.get());
		assertSame(previous, CurrentWindow.safeGet());
		assertTrue(event.isExecuted());
		assertNull(event.getException());
	}

	@Test
	public void shouldNotifySessionBeforeAndAfterTheRunnable()
	{
		Runnable runnable = mock(Runnable.class);
		Event event = createEventInWindow(runnable);

		event.execute();

		InOrder inOrder = inOrder(session, runnable);
		inOrder.verify(session).startHandlingEvent();
		inOrder.verify(runnable).run();
		inOrder.verify(session).stopHandlingEvent();
	}

	@Test
	public void shouldExecuteWithoutRunnable()
	{
		Event event = createEventInWindow(null);

		event.execute();

		assertTrue(event.isExecuted());
		assertNull(event.getException());
	}

	@Test
	public void shouldRecordExceptionAndStillFinishTheEvent()
	{
		IllegalStateException failure = new IllegalStateException("expected by the test");
		Event event = createEventInWindow(() -> {
			throw failure;
		});

		event.execute();

		assertSame(failure, event.getException());
		assertTrue(event.isExecuted());
		verify(session).stopHandlingEvent();
	}

	@Test
	public void shouldRecordCancellationAsException()
	{
		CancellationException cancelled = new CancellationException("cancelled by the test");
		Event event = createEventInWindow(() -> {
			throw cancelled;
		});

		event.execute();

		assertSame(cancelled, event.getException());
		assertTrue(event.isExecuted());
	}

	@Test
	public void shouldRecordFailureOfAfterExecuteWhenRunnableSucceeded()
	{
		IllegalArgumentException afterFailure = new IllegalArgumentException("after");
		Event event = new Event(session, () -> {
		}, 0, null)
		{
			@Override
			protected void afterExecute()
			{
				throw afterFailure;
			}
		};

		event.execute();

		assertSame(afterFailure, event.getException());
		assertTrue(event.isExecuted());
	}

	@Test
	public void shouldKeepFirstExceptionWhenAfterExecuteAlsoFails()
	{
		IllegalStateException first = new IllegalStateException("first");
		Event event = new Event(session, () -> {
			throw first;
		}, 0, null)
		{
			@Override
			protected void afterExecute()
			{
				throw new IllegalArgumentException("second");
			}
		};

		event.execute();

		assertSame(first, event.getException());
	}

	@Test
	public void shouldTrackSuspendAndResumeAndNotifySession()
	{
		Event event = new Event(session, null, 0, null);
		assertFalse(event.isSuspended());

		event.willSuspend();

		assertTrue(event.isSuspended());
		verify(session).stopHandlingEvent();
		verify(session, never()).startHandlingEvent();

		event.willResume();

		assertFalse(event.isSuspended());
		verify(session).startHandlingEvent();
	}

	@Test
	public void shouldTrackExecutionInBackground()
	{
		Event event = new Event(session, null, 0, null);
		assertFalse(event.isExecutingInBackground());

		event.executeInBackground();

		assertTrue(event.isExecutingInBackground());
	}

	@Test
	public void shouldCancelRunnableThatIsAFutureOnDestroy()
	{
		FutureTask<String> task = new FutureTask<>(() -> "never");

		new Event(session, task, 0, null).destroy();

		assertTrue(task.isCancelled());
	}

	@Test
	public void shouldIgnoreDestroyOfPlainRunnable()
	{
		Runnable runnable = mock(Runnable.class);

		new Event(session, runnable, 0, null).destroy();

		verify(runnable, never()).run();
	}
}
