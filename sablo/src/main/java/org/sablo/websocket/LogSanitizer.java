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

package org.sablo.websocket;

/**
 * Package-private helper that neutralises untrusted text before it is written to a log (CWE-117).
 */
final class LogSanitizer
{
	/** Maximum number of characters of client supplied text (Origin header, websocket message) written to the log. */
	static final int MAX_LOGGED_CLIENT_MESSAGE_LENGTH = 386;

	private LogSanitizer()
	{
	}

	/**
	 * Neutralise CR/LF (and other control chars) so untrusted text cannot forge extra log lines.
	 * CR becomes the two characters \r, LF becomes \n, other ISO control chars (except tab) become \\uXXXX.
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

	/**
	 * The http session id is a bearer credential, so only its first 7 characters are logged. This is the same prefix that
	 * {@link WebsocketSessionKey#toString()} uses, so the log line can be matched with the websocket session keys in the log.
	 */
	static String shortSessionId(String httpSessionId)
	{
		if (httpSessionId == null) return null;
		return httpSessionId.length() <= 7 ? httpSessionId : httpSessionId.substring(0, 7);
	}

	/**
	 * Sanitises, then if the result is longer than maxLength cuts it and appends "...(truncated, N chars total)".
	 */
	static String sanitizeForLog(String s, int maxLength)
	{
		String sanitized = sanitizeForLog(s);
		if (sanitized == null || sanitized.length() <= maxLength) return sanitized;
		return sanitized.substring(0, maxLength) + "...(truncated, " + sanitized.length() + " chars total)";
	}
}
