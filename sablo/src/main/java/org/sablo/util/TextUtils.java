/*
 * Copyright (C) 2017 Servoy BV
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

package org.sablo.util;

import java.util.regex.Pattern;

/**
 * @author rgansevles
 *
 */
@SuppressWarnings("nls")
public class TextUtils
{

	private static Pattern regexP1 = Pattern.compile("(?m:^\\s*/\\*\\* )"); // /**space
	private static Pattern regexP2 = Pattern.compile("(?m:^\\s*/\\*\\*)"); // /**
	private static Pattern regexP3 = Pattern.compile("(?m:^\\s*/\\* )"); // /*space
	private static Pattern regexP4 = Pattern.compile("(?m:^\\s*/\\*)"); // /*
	private static Pattern regexP5 = Pattern.compile("(?m:\\s*\\*/)"); // */
	private static Pattern regexP6 = Pattern.compile("(?m:^\\s*\\* )"); // *space
	private static Pattern regexP7 = Pattern.compile("(?m:^\\s*\\*)"); // *

	/**
	 * This only strips down some whitespace as well as start/end block comment chars. It does not look for one line comments, so //.
	 */
	public static String stripCommentStartMiddleAndEndChars(String doc)
	{
		String stripped = doc;
		stripped = regexP1.matcher(stripped).replaceAll("");
		stripped = regexP2.matcher(stripped).replaceAll("");
		stripped = regexP3.matcher(stripped).replaceAll("");
		stripped = regexP4.matcher(stripped).replaceAll("");
		stripped = regexP5.matcher(stripped).replaceAll("");
		stripped = regexP6.matcher(stripped).replaceAll("");
		return regexP7.matcher(stripped).replaceAll("");
	}

	public static String newLinesToBackslashN(String source)
	{
		return source.replace("\r\n", "\n");
	}

	/**
	 * Escape the input string so that it the result can be used in javascript surrounded in double quotes.
	 * The result is also safe inside an inline script element (no raw <, >, & or line breaks).
	 * @param s
	 * @return
	 */
	public static final String escapeForDoubleQuotedJavascript(String s)
	{
		if (s == null)
		{
			return s;
		}

		int len = s.length();
		int first = -1;
		for (int i = 0; i < len; i++)
		{
			if (needsJsEscape(s.charAt(i)))
			{
				first = i;
				break;
			}
		}
		if (first == -1)
		{
			return s;
		}

		StringBuilder escaped = new StringBuilder(len + 16);
		escaped.append(s, 0, first);
		for (int i = first; i < len; i++)
		{
			char c = s.charAt(i);
			switch (c)
			{
				case '"' :
				case '\\' :
					escaped.append('\\').append(c);
					break;
				case '\n' :
					escaped.append("\\n");
					break;
				case '\r' :
					escaped.append("\\r");
					break;
				case '<' :
					escaped.append("\\u003C");
					break;
				case '>' :
					escaped.append("\\u003E");
					break;
				case '&' :
					escaped.append("\\u0026");
					break;
				case '\'' :
					escaped.append("\\u0027");
					break;
				default :
					if (needsJsEscape(c))
					{
						escaped.append(String.format("\\u%04X", Integer.valueOf(c)));
					}
					else
					{
						escaped.append(c);
					}
			}
		}

		return escaped.toString();
	}

	private static boolean needsJsEscape(char c)
	{
		// U+2028 and U+2029 are written as char codes, a unicode escape here would be a raw line separator in the source
		return c < 0x20 || c == '"' || c == '\\' || c == '<' || c == '>' || c == '&' || c == '\'' || c == 0x2028 || c == 0x2029;
	}

	/**
	 * Escape the input string so that the result can be used in HTML text or in a single or double quoted attribute value.
	 * This does not validate or encode URLs, a value used in a URL attribute (href, src) still needs that from the caller.
	 * @param s
	 * @return the escaped string, the same instance if nothing needs escaping, null if s is null
	 */
	public static final String escapeForHtml(String s)
	{
		if (s == null)
		{
			return s;
		}

		int len = s.length();
		StringBuilder escaped = null;
		for (int i = 0; i < len; i++)
		{
			char c = s.charAt(i);
			String rep;
			switch (c)
			{
				case '&' :
					rep = "&amp;";
					break;
				case '<' :
					rep = "&lt;";
					break;
				case '>' :
					rep = "&gt;";
					break;
				case '"' :
					rep = "&quot;";
					break;
				case '\'' :
					rep = "&#39;";
					break;
				default :
					rep = null;
			}
			if (rep != null)
			{
				if (escaped == null)
				{
					escaped = new StringBuilder(len + 16);
					escaped.append(s, 0, i);
				}
				escaped.append(rep);
			}
			else if (escaped != null)
			{
				escaped.append(c);
			}
		}

		return escaped == null ? s : escaped.toString();
	}
}
