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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * @author rgansevles
 *
 */
@SuppressWarnings("nls")
public class TextUtilsTest
{
	@Test
	public void shoulEscapeDoubleQuote()
	{
		assertEquals("\\\"", TextUtils.escapeForDoubleQuotedJavascript("\""));
		assertEquals("abc\\\"", TextUtils.escapeForDoubleQuotedJavascript("abc\""));
		assertEquals("\\\"xyz", TextUtils.escapeForDoubleQuotedJavascript("\"xyz"));
		assertEquals("\\\"x\\\"", TextUtils.escapeForDoubleQuotedJavascript("\"x\""));
	}

	@Test
	public void shoulEscapeEscape()
	{
		assertEquals("\\\\", TextUtils.escapeForDoubleQuotedJavascript("\\"));
		assertEquals("a\\\\tb", TextUtils.escapeForDoubleQuotedJavascript("a\\tb"));
		assertEquals("a\\\\\\\"b", TextUtils.escapeForDoubleQuotedJavascript("a\\\"b"));
	}

	@Test
	public void shouldEscapeSingleQuoteAsUnicode()
	{
		assertEquals("\\u0027", TextUtils.escapeForDoubleQuotedJavascript("'"));
		assertEquals("x\\u0027y", TextUtils.escapeForDoubleQuotedJavascript("x'y"));
	}

	@Test
	public void shouldNotEscapeNull()
	{
		assertNull(TextUtils.escapeForDoubleQuotedJavascript(null));
	}

	@Test
	public void shouldEscapeLineBreaks()
	{
		assertEquals("a\\nb", TextUtils.escapeForDoubleQuotedJavascript("a\nb"));
		assertEquals("a\\rb", TextUtils.escapeForDoubleQuotedJavascript("a\rb"));
		assertEquals("a\\r\\nb", TextUtils.escapeForDoubleQuotedJavascript("a\r\nb"));
	}

	@Test
	public void shouldEscapeLineAndParagraphSeparators()
	{
		assertEquals("a\\u2028b", TextUtils.escapeForDoubleQuotedJavascript("a" + (char)0x2028 + "b"));
		assertEquals("a\\u2029b", TextUtils.escapeForDoubleQuotedJavascript("a" + (char)0x2029 + "b"));
	}

	@Test
	public void shouldEscapeHtmlSensitiveCharacters()
	{
		assertEquals("\\u003C", TextUtils.escapeForDoubleQuotedJavascript("<"));
		assertEquals("\\u003E", TextUtils.escapeForDoubleQuotedJavascript(">"));
		assertEquals("\\u0026", TextUtils.escapeForDoubleQuotedJavascript("&"));
	}

	@Test
	public void shouldNeutralizeScriptEndAndHtmlComment()
	{
		String script = TextUtils.escapeForDoubleQuotedJavascript("x</script><script>alert(1)</script>");
		String comment = TextUtils.escapeForDoubleQuotedJavascript("<!-- x -->");

		assertEquals("x\\u003C/script\\u003E\\u003Cscript\\u003Ealert(1)\\u003C/script\\u003E", script);
		assertEquals("\\u003C!-- x --\\u003E", comment);
	}

	@ParameterizedTest
	@CsvSource({ "0,\\u0000", "1,\\u0001", "8,\\u0008", "9,\\u0009", "11,\\u000B", "12,\\u000C", "31,\\u001F" })
	public void shouldEscapeOtherControlCharacters(int code, String expected)
	{
		assertEquals("a" + expected + "b", TextUtils.escapeForDoubleQuotedJavascript("a" + (char)code + "b"));
	}

	@Test
	public void shouldReturnSameInstanceWhenNothingToEscape()
	{
		String plain = "Hello world 123 /-._ \u00e9\u4e2d";

		assertSame(plain, TextUtils.escapeForDoubleQuotedJavascript(plain));
		assertSame("", TextUtils.escapeForDoubleQuotedJavascript(""));
	}

	@Test
	public void shouldEscapeOnlyWhatNeedsEscapingInMixedInput()
	{
		assertEquals("ok \\\"q\\\" \\u0027s\\u0027 \\\\ \\n end", TextUtils.escapeForDoubleQuotedJavascript("ok \"q\" 's' \\ \n end"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// escapeForHtml

	@Test
	public void shouldEscapeHtmlNull()
	{
		assertNull(TextUtils.escapeForHtml(null));
	}

	@ParameterizedTest
	@CsvSource(quoteCharacter = '`', value = { "`&`,`&amp;`", "`<`,`&lt;`", "`>`,`&gt;`", "`\"`,`&quot;`", "`'`,`&#39;`" })
	public void shouldEscapeHtmlCharacters(String in, String expected)
	{
		assertEquals(expected, TextUtils.escapeForHtml(in));
		assertEquals("a" + expected + "b", TextUtils.escapeForHtml("a" + in + "b"));
	}

	@Test
	public void shouldNotDoubleEscapeInOnePass()
	{
		assertEquals("&amp;lt;", TextUtils.escapeForHtml("&lt;"));
		assertEquals("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;", TextUtils.escapeForHtml("<script>alert('x')</script>"));
		assertEquals("a=b&amp;c=d", TextUtils.escapeForHtml("a=b&c=d"));
	}

	@Test
	public void shouldReturnSameInstanceForPlainHtmlText()
	{
		String plain = "solutions/my-sol_1.0/\\ $1 \n \u00e9";

		assertSame(plain, TextUtils.escapeForHtml(plain));
		assertSame("", TextUtils.escapeForHtml(""));
	}
}
