/*
 * Copyright (C) 2018 Servoy BV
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

package org.sablo.services.server;

import org.json.JSONObject;
import org.sablo.websocket.IServerService;
import org.sablo.websocket.IWebsocketSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @author lvostinar
 *
 */
public class ConsoleLoggerServiceHandler implements IServerService
{
	public static final Logger log = LoggerFactory.getLogger("org.sablo.BrowserConsole");

	private final IWebsocketSession session;

	private String msg = null;

	public ConsoleLoggerServiceHandler(IWebsocketSession session)
	{
		this.session = session;
	}

	@Override
	public Object executeMethod(String methodName, JSONObject args) throws Exception
	{
		String message = sanitizeForLog(getInformationMessage(args.optString("message")));
		switch (methodName)
		{
			case "error" :
			{
				log.error(message);
				break;
			}

			case "warn" :
			{
				if (msg == null || !msg.equals(message))
				{
					msg = message;
					log.warn(message);
				}
				break;
			}

			case "info" :
			{
				log.info(message);
				break;
			}
			case "debug" :
			{
				log.debug(message);
				break;
			}
			default :
				log.warn("Method not implemented: '" + sanitizeForLog(methodName) + "'");
		}
		return null;
	}

	/**
	 * Neutralise CR/LF (and other control chars) so untrusted text cannot forge extra log lines.
	 * Same behavior as org.sablo.websocket.LogSanitizer (duplicated to keep the exported API stable).
	 */
	static String sanitizeForLog(String s)
	{
		if (s == null) return null;
		StringBuilder sb = null;
		for (int i = 0; i < s.length(); i++)
		{
			char c = s.charAt(i);
			String replacement = null;
			if (c == '\r') replacement = "\\r";
			else if (c == '\n') replacement = "\\n";
			else if (c != '\t' && Character.isISOControl(c)) replacement = String.format("\\u%04x", Integer.valueOf(c));
			if (replacement != null)
			{
				if (sb == null) sb = new StringBuilder(s.length() + 16).append(s, 0, i);
				sb.append(replacement);
			}
			else if (sb != null) sb.append(c);
		}
		return sb == null ? s : sb.toString();
	}

	protected String getInformationMessage(String message)
	{
		return message;
	}

	protected IWebsocketSession getSession()
	{
		return session;
	}
}
