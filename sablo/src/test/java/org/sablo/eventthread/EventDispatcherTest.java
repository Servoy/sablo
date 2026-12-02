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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sablo.websocket.IWebsocketSession;
import org.sablo.websocket.WebsocketSessionKey;

/**
 * Unit tests for the {@link EventDispatcher}: ordering, event levels, suspend / resume / cancel / timeout, nested events and shutdown.<br/>
 * The dispatcher runs on its own thread; the tests only synchronize through latches (never through sleeps) and queue events before starting the thread
 * where the order of execution has to be deterministic.
 */
@SuppressWarnings("nls")
@Timeout(30)
public class EventDispatcherTest
{
	private final IWebsocketSession session = mock(IWebsocketSession.class);
	private final List<String> order = Collections.synchronizedList(new ArrayList<>());

	private EventDispatcher dispatcher;
	private Thread dispatcherThread;

	@BeforeEach
	public void setUp()
	{
		when(session.getSessionKey()).thenReturn(new WebsocketSessionKey("http-session", 1));
		dispatcher = new EventDispatcher(session);
	}

	@AfterEach
	public void tearDown() throws InterruptedException
	{
		dispatcher.destroy();
		if (dispatcherThread != null) dispatcherThread.join(5000);
	}

	private void startDispatcher()
	{
		dispatcherThread = new Thread(dispatcher, "test-event-dispatcher");
		dispatcherThread.setDaemon(true);
		dispatcherThread.start();
	}

	private static void await(CountDownLatch latch) throws InterruptedException
	{
		assertTrue(latch.await(10, TimeUnit.SECONDS), "timed out waiting for the event dispatcher");
	}

	private static final class BoomError extends Error
	{
		private static final long serialVersionUID = 1L;
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// basic dispatching

	@Test
	public void shouldRunPostedEventOnTheDispatcherThread() throws Exception
	{
		AtomicReference<Thread> ranOn = new AtomicReference<>();
		AtomicReference<Boolean> sawDispatchThread = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		assertFalse(dispatcher.isEventDispatchThread()); // not started yet
		startDispatcher();

		dispatcher.postEvent(() -> {
			ranOn.set(Thread.currentThread());
			sawDispatchThread.set(Boolean.valueOf(dispatcher.isEventDispatchThread()));
			done.countDown();
		});
		await(done);

		assertSame(dispatcherThread, ranOn.get());
		assertEquals(Boolean.TRUE, sawDispatchThread.get());
		assertFalse(dispatcher.isEventDispatchThread()); // the test thread is not the dispatch thread
	}

	@Test
	public void shouldRunEventsInPostingOrder() throws Exception
	{
		CountDownLatch done = new CountDownLatch(5);
		for (int i = 0; i < 5; i++)
		{
			int nr = i;
			dispatcher.postEvent(() -> {
				order.add("event" + nr);
				done.countDown();
			});
		}
		startDispatcher();
		await(done);

		assertEquals(List.of("event0", "event1", "event2", "event3", "event4"), order);
	}

	@Test
	public void shouldQueueEventsAddedFromAnotherThread() throws Exception
	{
		AtomicReference<Thread> first = new AtomicReference<>();
		AtomicReference<Thread> second = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(2);
		startDispatcher();

		dispatcher.addEvent(() -> {
			first.set(Thread.currentThread());
			done.countDown();
		});
		dispatcher.addEvent(() -> {
			second.set(Thread.currentThread());
			done.countDown();
		}, IEventDispatcher.EVENT_LEVEL_DEFAULT);
		await(done);

		assertSame(dispatcherThread, first.get());
		assertSame(dispatcherThread, second.get());
	}

	@Test
	public void shouldRunEventAddedOnDispatcherThreadRightAway() throws Exception
	{
		CountDownLatch done = new CountDownLatch(1);
		startDispatcher();

		dispatcher.postEvent(() -> {
			order.add("outer-start");
			dispatcher.addEvent(() -> order.add("inner"));
			order.add("outer-end");
			done.countDown();
		});
		await(done);

		assertEquals(List.of("outer-start", "inner", "outer-end"), order);
	}

	@Test
	public void shouldNotRunLowLevelEventRightAwayWhileDispatchingHigherLevel() throws Exception
	{
		Object suspendId = Integer.valueOf(1);
		CountDownLatch done = new CountDownLatch(2);
		dispatcher.postEvent(() -> {
			order.add("A-before");
			try
			{
				dispatcher.suspend(suspendId, 500, 10000);
			}
			catch (CancellationException | TimeoutException e)
			{
				order.add("A-failed " + e);
			}
			order.add("A-after");
			done.countDown();
		});
		dispatcher.postEvent(() -> {
			order.add("high-start");
			dispatcher.addEvent(() -> order.add("late"), IEventDispatcher.EVENT_LEVEL_DEFAULT); // level 0 < 500 that is being dispatched: must be queued
			order.add("high-end");
			dispatcher.resume(suspendId);
			done.countDown();
		}, 500);
		startDispatcher();
		await(done);
		// "late" runs after the suspended event is finished
		dispatcher.postEvent(() -> order.add("marker"));
		CountDownLatch marker = new CountDownLatch(1);
		dispatcher.postEvent(marker::countDown);
		await(marker);

		assertEquals(List.of("A-before", "high-start", "high-end", "A-after", "late", "marker"), order);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// suspend / resume / cancel / timeout

	@Test
	public void shouldDispatchOtherEventsWhileSuspendedAndContinueOnResume() throws Exception
	{
		Object suspendId = "suspend-id";
		CountDownLatch done = new CountDownLatch(2);
		dispatcher.postEvent(() -> {
			order.add("A-before");
			try
			{
				dispatcher.suspend(suspendId);
			}
			catch (CancellationException | TimeoutException e)
			{
				order.add("A-failed " + e);
			}
			order.add("A-after");
			done.countDown();
		});
		dispatcher.postEvent(() -> {
			order.add("B");
			dispatcher.resume(suspendId);
			done.countDown();
		});
		startDispatcher();
		await(done);

		assertEquals(List.of("A-before", "B", "A-after"), order);
	}

	@Test
	public void shouldOnlyDispatchEventsOfHighEnoughLevelWhileSuspended() throws Exception
	{
		Object suspendId = Integer.valueOf(1);
		CountDownLatch done = new CountDownLatch(3);
		dispatcher.postEvent(() -> {
			order.add("A-before");
			try
			{
				dispatcher.suspend(suspendId, IEventDispatcher.EVENT_LEVEL_SYNC_API_CALL, 10000);
			}
			catch (CancellationException | TimeoutException e)
			{
				order.add("A-failed " + e);
			}
			order.add("A-after");
			done.countDown();
		});
		dispatcher.postEvent(() -> {
			order.add("low");
			done.countDown();
		}, IEventDispatcher.EVENT_LEVEL_DEFAULT);
		dispatcher.postEvent(() -> {
			order.add("high");
			dispatcher.resume(suspendId);
			done.countDown();
		}, IEventDispatcher.EVENT_LEVEL_SYNC_API_CALL);
		startDispatcher();
		await(done);

		// the low level event had to wait until the suspended event was finished, the high level one could run while it was suspended
		assertEquals(List.of("A-before", "high", "A-after", "low"), order);
	}

	@Test
	public void shouldTimeOutWhenSuspendIsNotResumed() throws Exception
	{
		AtomicReference<Exception> caught = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		startDispatcher();

		dispatcher.postEvent(() -> {
			try
			{
				dispatcher.suspend("never-resumed", IEventDispatcher.EVENT_LEVEL_DEFAULT, 100);
			}
			catch (CancellationException | TimeoutException e)
			{
				caught.set(e);
			}
			done.countDown();
		});
		await(done);

		assertInstanceOf(TimeoutException.class, caught.get());
		assertTrue(caught.get().getMessage().contains("never-resumed"));
	}

	@Test
	public void shouldCancelSuspendWithReason() throws Exception
	{
		Integer suspendId = Integer.valueOf(7);
		AtomicReference<Exception> caught = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(2);
		dispatcher.postEvent(() -> {
			try
			{
				dispatcher.suspend(suspendId, IEventDispatcher.EVENT_LEVEL_DEFAULT, 10000);
			}
			catch (CancellationException | TimeoutException e)
			{
				caught.set(e);
			}
			done.countDown();
		});
		dispatcher.postEvent(() -> {
			dispatcher.cancelSuspend(suspendId, "user pressed cancel");
			done.countDown();
		});
		startDispatcher();
		await(done);

		assertInstanceOf(CancellationException.class, caught.get());
		assertTrue(caught.get().getMessage().contains("user pressed cancel"));
		assertTrue(caught.get().getMessage().contains("(7)"));
	}

	@Test
	public void shouldUseDefaultReasonWhenCancellingWithoutOne() throws Exception
	{
		Integer suspendId = Integer.valueOf(8);
		AtomicReference<Exception> caught = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(2);
		dispatcher.postEvent(() -> {
			try
			{
				dispatcher.suspend(suspendId, IEventDispatcher.EVENT_LEVEL_DEFAULT, 10000);
			}
			catch (CancellationException | TimeoutException e)
			{
				caught.set(e);
			}
			done.countDown();
		});
		dispatcher.postEvent(() -> {
			dispatcher.cancelSuspend(suspendId, null);
			dispatcher.cancelSuspend(Integer.valueOf(999), "unknown id is ignored");
			done.countDown();
		});
		startDispatcher();
		await(done);

		assertInstanceOf(CancellationException.class, caught.get());
		assertTrue(caught.get().getMessage().contains("unspecified"));
	}

	@Test
	public void shouldIgnoreSuspendResumeAndCancelFromOtherThreads() throws Exception
	{
		// all of these only log an error when not called on the event dispatch thread
		assertDoesNotThrow(() -> dispatcher.suspend("x"));
		assertDoesNotThrow(() -> dispatcher.suspend("x", IEventDispatcher.EVENT_LEVEL_DEFAULT, 10));
		assertDoesNotThrow(() -> dispatcher.resume("x"));
		assertDoesNotThrow(() -> dispatcher.cancelSuspend(Integer.valueOf(1), "reason"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// events added by running events

	@Test
	public void shouldRunEventsAddedByCurrentEventStackBeforeContinuing() throws Exception
	{
		CountDownLatch done = new CountDownLatch(3);
		// 'unrelated' is queued before the running event adds its child; it must not be dispatched by the nested loop
		dispatcher.postEvent(() -> {
			order.add("A-start");
			dispatcher.postEvent(() -> {
				order.add("child");
				done.countDown();
			});
			dispatcher.runEventsAddedByCurrentEventStack();
			order.add("A-end");
			done.countDown();
		});
		dispatcher.postEvent(() -> {
			order.add("unrelated");
			done.countDown();
		});
		startDispatcher();
		await(done);

		assertEquals(List.of("A-start", "child", "A-end", "unrelated"), order);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// errors in events

	@Test
	public void shouldKeepDispatchingAfterEventThrowsException() throws Exception
	{
		CountDownLatch next = new CountDownLatch(1);
		startDispatcher();

		dispatcher.postEvent(() -> {
			throw new IllegalStateException("expected by the test");
		});
		dispatcher.postEvent(next::countDown);

		await(next);
	}

	@Test
	public void shouldHandleErrorThrownByEventAndKeepDispatching() throws Exception
	{
		AtomicReference<Throwable> handled = new AtomicReference<>();
		CountDownLatch handledLatch = new CountDownLatch(1);
		CountDownLatch next = new CountDownLatch(1);
		dispatcher = new EventDispatcher(session)
		{
			@Override
			protected void handleException(Event event, Throwable t)
			{
				handled.set(t);
				handledLatch.countDown();
			}
		};
		BoomError boom = new BoomError();
		dispatcher.postEvent(() -> {
			throw boom;
		});
		dispatcher.postEvent(next::countDown);
		startDispatcher();

		await(handledLatch);
		await(next);

		assertSame(boom, handled.get());
	}

	@Test
	public void shouldSurviveErrorInDefaultExceptionHandler() throws Exception
	{
		CountDownLatch next = new CountDownLatch(1);
		dispatcher.postEvent(() -> {
			throw new BoomError(); // not caught by Event, so it reaches the (logging only) default handleException
		});
		dispatcher.postEvent(next::countDown);
		startDispatcher();

		await(next);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// shutdown, interrupt, immediate events

	@Test
	public void shouldStopDispatcherThreadOnDestroy() throws Exception
	{
		CountDownLatch running = new CountDownLatch(1);
		startDispatcher();
		dispatcher.postEvent(running::countDown);
		await(running);

		dispatcher.destroy();
		dispatcherThread.join(10000);

		assertFalse(dispatcherThread.isAlive());
	}

	@Test
	public void shouldCancelFutureEventsPostedAfterDestroy()
	{
		dispatcher.destroy();
		FutureTask<String> task = new FutureTask<>(() -> "never");

		dispatcher.postEvent(task);

		assertTrue(task.isCancelled());
	}

	@Test
	public void shouldCancelPendingFutureEventsWhenRunEnds()
	{
		FutureTask<String> pending = new FutureTask<>(() -> "never");
		dispatcher.postEvent(pending);
		dispatcher.destroy();

		dispatcher.run(); // returns right away because it was destroyed, and then cancels what was still queued

		assertTrue(pending.isCancelled());
	}

	@Test
	public void shouldReportStackAndKeepWorkingAfterInterrupt() throws Exception
	{
		assertEquals("", dispatcher.interruptEventThread()); // not started yet, so there is no thread to interrupt
		CountDownLatch running = new CountDownLatch(1);
		CountDownLatch afterInterrupt = new CountDownLatch(1);
		startDispatcher();
		dispatcher.postEvent(running::countDown);
		await(running);

		String stack = dispatcher.interruptEventThread();

		assertNotNull(stack);
		assertFalse(stack.isEmpty());
		dispatcher.postEvent(afterInterrupt::countDown);
		await(afterInterrupt);
	}

	@Test
	public void shouldCollectImmediateRunnablesAndClearThem()
	{
		Runnable first = () -> {
		};
		Runnable second = () -> {
		};
		dispatcher.addImmediateEvent(first);
		dispatcher.addImmediateEvent(second);

		assertEquals(List.of(first, second), dispatcher.getExecuteImmediateRunnablesAndClearList());
		assertTrue(dispatcher.getExecuteImmediateRunnablesAndClearList().isEmpty());
	}

	@Test
	public void emptyDispatcherShouldDoNothing() throws Exception
	{
		IEventDispatcher empty = IEventDispatcher.EMPTY;

		assertTrue(empty.isEventDispatchThread());
		assertNull(empty.interruptEventThread());
		assertNull(empty.getExecuteImmediateRunnablesAndClearList());
		assertDoesNotThrow(() -> {
			empty.run();
			empty.addEvent(() -> order.add("never"));
			empty.addEvent(() -> order.add("never"), 0);
			empty.postEvent(() -> order.add("never"));
			empty.postEvent(() -> order.add("never"), 0);
			empty.addImmediateEvent(() -> order.add("never"));
			empty.suspend("id");
			empty.suspend("id", 0, 1);
			empty.resume("id");
			empty.cancelSuspend(Integer.valueOf(1), "reason");
			empty.destroy();
		});
		assertTrue(order.isEmpty());
	}
}
