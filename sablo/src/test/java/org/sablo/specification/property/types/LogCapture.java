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

package org.sablo.specification.property.types;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;

/**
 * Test helper (no tests in here): collects the formatted messages and the level names (ERROR, WARN, INFO, DEBUG, TRACE) of every event that is logged to the
 * slf4j logger with the given name. Sablo logs through slf4j; the build (Maven) binds it to log4j2, but an IDE test run may bind it to java.util.logging, so the
 * events are captured on both backends (only the one that is actually bound produces events). Everything is removed again by {@link #close()}.
 */
@SuppressWarnings("nls")
final class LogCapture implements AutoCloseable
{
	private final String loggerName;
	private final List<String> messages = new CopyOnWriteArrayList<>();
	private final List<String> levels = new CopyOnWriteArrayList<>();

	private final LoggerContext context;
	private final Configuration configuration;
	private final AbstractAppender appender;

	private final java.util.logging.Logger julLogger; // strong reference: java.util.logging only holds loggers weakly
	private final java.util.logging.Level previousJulLevel;
	private final boolean previousJulUseParent;
	private final Handler julHandler;

	LogCapture(String loggerName)
	{
		this.loggerName = loggerName;

		// log4j2 backend
		context = (LoggerContext)LogManager.getContext(false);
		configuration = context.getConfiguration();
		appender = new AbstractAppender("LogCapture-" + loggerName, null, null, true, Property.EMPTY_ARRAY)
		{
			@Override
			public void append(LogEvent event)
			{
				messages.add(event.getMessage().getFormattedMessage());
				levels.add(event.getLevel() == Level.WARN ? "WARN" : event.getLevel().name());
			}
		};
		appender.start();
		LoggerConfig ownConfig = new LoggerConfig(loggerName, Level.ALL, false);
		ownConfig.addAppender(appender, null, null);
		configuration.addLogger(loggerName, ownConfig);
		context.updateLoggers();

		// java.util.logging backend
		julLogger = java.util.logging.Logger.getLogger(loggerName);
		previousJulLevel = julLogger.getLevel();
		previousJulUseParent = julLogger.getUseParentHandlers();
		julHandler = new Handler()
		{
			@Override
			public void publish(LogRecord record)
			{
				messages.add(new SimpleFormatter().formatMessage(record));
				int level = record.getLevel().intValue();
				levels.add(level >= java.util.logging.Level.SEVERE.intValue() ? "ERROR"
					: level >= java.util.logging.Level.WARNING.intValue() ? "WARN"
						: level >= java.util.logging.Level.INFO.intValue() ? "INFO" : level >= java.util.logging.Level.FINE.intValue() ? "DEBUG" : "TRACE");
			}

			@Override
			public void flush()
			{
			}

			@Override
			public void close()
			{
			}
		};
		julHandler.setLevel(java.util.logging.Level.ALL);
		julLogger.setLevel(java.util.logging.Level.ALL);
		julLogger.setUseParentHandlers(false);
		julLogger.addHandler(julHandler);
	}

	List<String> messages()
	{
		return messages;
	}

	List<String> levels()
	{
		return levels;
	}

	@Override
	public void close()
	{
		configuration.removeLogger(loggerName);
		appender.stop();
		context.updateLoggers();

		julLogger.removeHandler(julHandler);
		julLogger.setLevel(previousJulLevel);
		julLogger.setUseParentHandlers(previousJulUseParent);
	}
}
