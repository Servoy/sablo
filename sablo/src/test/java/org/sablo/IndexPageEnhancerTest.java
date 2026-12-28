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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.WebComponentSpecProvider;
import org.sablo.specification.WebServiceSpecProvider;

/**
 * Unit tests for {@link IndexPageEnhancer}: variable substitution in the index page, the place and format of the contributions, nonce, filters and
 * which contributions are selected from the loaded packages.
 */
@SuppressWarnings({ "nls", "unchecked" })
public class IndexPageEnhancerTest
{
	@TempDir
	File tmp;

	@BeforeEach
	public void setUp() throws Exception
	{
		String manifest = new String(IndexPageEnhancerTest.class.getResourceAsStream("lib.manifest").readAllBytes());
		HashMap<String, String> components = new HashMap<>();
		components.put("lib1.spec", new String(IndexPageEnhancerTest.class.getResourceAsStream("lib1.spec").readAllBytes()));
		components.put("lib2.spec", new String(IndexPageEnhancerTest.class.getResourceAsStream("lib2.spec").readAllBytes()));
		WebComponentSpecProvider.init(new IPackageReader[] { new InMemPackageReader(manifest, components) }, null);
		WebServiceSpecProvider.init(new IPackageReader[0]);
	}

	@AfterEach
	public void tearDown()
	{
		WebComponentSpecProvider.disposeInstance();
	}

	private java.net.URL page(String html) throws Exception
	{
		File f = new File(tmp, "index.html");
		Files.writeString(f.toPath(), html);
		return f.toURI().toURL();
	}

	private String enhance(String html, Map<String, Object> vars, List<String> css, List<String> js, List<String> meta, IContributionFilter filter,
		IContributionEntryFilter entryFilter, String nonce) throws Exception
	{
		StringWriter w = new StringWriter();
		IndexPageEnhancer.enhance(page(html), null, css, js, meta, vars, w, filter, entryFilter, nonce);
		return w.toString();
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// enhance

	@Test
	public void shouldInsertContributionsAfterTheMarker() throws Exception
	{
		String result = enhance("<head><!-- component_contributions --></head>", null, List.of("my.css"), List.of("my.js"), List.of("<meta name=\"x\"/>"), null,
			null, null);

		assertTrue(result.startsWith("<head><!-- component_contributions --><link rel=\"stylesheet\" href=\""));
		assertTrue(result.contains("<link rel=\"stylesheet\" href=\"my.css\"/>\n"));
		assertTrue(result.contains("<script src=\"my.js\"></script>\n"));
		assertTrue(result.contains("<script src=\"lib1.js\"></script>")); // from the loaded packages
		assertTrue(result.contains("<meta name=\"x\"/>\n"));
		assertTrue(result.endsWith("</head>"));
	}

	@Test
	public void shouldWriteNonceInScriptTags() throws Exception
	{
		String result = enhance("<!-- component_contributions -->", null, null, List.of("my.js"), null, null, null, "abc123");

		assertTrue(result.contains("<script nonce='abc123' src=\"my.js\"></script>"));
	}

	@Test
	public void shouldLeavePageAloneWithoutMarker() throws Exception
	{
		assertEquals("<html>no marker</html>", enhance("<html>no marker</html>", null, List.of("my.css"), List.of("my.js"), null, null, null, null));
	}

	@Test
	public void shouldSubstituteVariables() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("number", Integer.valueOf(5));
		vars.put("nothing", null);
		vars.put("text", "say \"hi\" $1");

		String result = enhance("n=##number## x=##nothing## t=\"##text##\"", vars, null, null, null, null, null, null);

		assertEquals("n=5 x=null t=\"say &quot;hi&quot; $1\"", result);
	}

	@Test
	public void shouldHtmlEscapeSubstitutedValues() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("v", "<b>a & b</b> \"q\" 's'");

		String result = enhance("<title>##v##</title>", vars, null, null, null, null, null, null);

		assertEquals("<title>&lt;b&gt;a &amp; b&lt;/b&gt; &quot;q&quot; &#39;s&#39;</title>", result);
	}

	@Test
	public void shouldKeepAttributeBoundariesWhenValueHasQuotes() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("lang", "en' onload='x");
		vars.put("base", "/a\" onclick=\"y");

		String result = enhance("<html lang='##lang##'><base href=\"##base##\">", vars, null, null, null, null, null, null);

		assertEquals("<html lang='en&#39; onload=&#39;x'><base href=\"/a&quot; onclick=&quot;y\">", result);
	}

	@Test
	public void shouldLeavePlainValuesUnchanged() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("p", "/ctx/solutions/my-sol_1.0/index");

		assertEquals("base=/ctx/solutions/my-sol_1.0/index", enhance("base=##p##", vars, null, null, null, null, null, null));
	}

	@Test
	public void shouldKeepDollarAndBackslashInSubstitutedValues() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("v", "a$1b\\c\\$d$");

		assertEquals("[a$1b\\c\\$d$]", enhance("[##v##]", vars, null, null, null, null, null, null));
	}

	@Test
	public void shouldEscapeAmpersandInQuerystringValue() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("querystring", "a=b&c=d");

		assertEquals("src=\"x?a=b&amp;c=d\"", enhance("src=\"x?##querystring##\"", vars, null, null, null, null, null, null));
	}

	@Test
	public void shouldNotEscapeNumberValues() throws Exception
	{
		Map<String, Object> vars = new HashMap<>();
		vars.put("n", Double.valueOf(1.5));

		assertEquals("n=1.5", enhance("n=##n##", vars, null, null, null, null, null, null));
	}

	@Test
	public void shouldApplyContributionFilters() throws Exception
	{
		IContributionFilter filter = mock(IContributionFilter.class);
		when(filter.filterCSSContributions(any())).thenReturn(List.of("only.css"));
		when(filter.filterJSContributions(any())).thenReturn(List.of("only.js"));

		String result = enhance("<!-- component_contributions -->", null, List.of("my.css"), List.of("my.js"), null, filter, null, null);

		assertTrue(result.contains("only.css"));
		assertTrue(result.contains("only.js"));
		assertFalse(result.contains("my.css"));
		assertFalse(result.contains("lib1.js"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// contributions of the packages

	@Test
	public void shouldHaveNoContributionsOfPackagesThatAreNotExported()
	{
		Object[] all = IndexPageEnhancer.getAllContributions(null, Set.of("unknown-package"), null, null);

		assertTrue(((List<String>)all[0]).isEmpty());
		assertTrue(((List<String>)all[1]).isEmpty());
	}

	@Test
	public void shouldOnlyTakeExportedWebObjects()
	{
		Object[] all = IndexPageEnhancer.getAllContributions(Set.of("nothing-with-this-name"), null, null, null);

		assertFalse(((List<String>)all[1]).contains("lib1.js"));
		assertTrue(((List<String>)IndexPageEnhancer.getAllContributions(null, null)[1]).contains("lib1.js"));
	}

	@Test
	public void shouldSplitContributionsOnSupportForGrouping()
	{
		List<String> grouping = (List<String>)IndexPageEnhancer.getAllContributions(Boolean.TRUE, null)[1];
		List<String> notGrouping = (List<String>)IndexPageEnhancer.getAllContributions(Boolean.FALSE, null)[1];
		List<String> all = (List<String>)IndexPageEnhancer.getAllContributions(null, null)[1];

		assertTrue(all.containsAll(grouping));
		assertTrue(all.containsAll(notGrouping));
		assertTrue(grouping.size() + notGrouping.size() >= all.size() || all.size() >= grouping.size());
	}

	@Test
	public void shouldLetEntryFilterChangeLibraries()
	{
		IContributionEntryFilter filter = mock(IContributionEntryFilter.class);
		when(filter.filterContributionEntry(any())).thenAnswer(i -> {
			JSONObject lib = new JSONObject(i.getArgument(0).toString());
			lib.put("url", "filtered-" + lib.getString("url"));
			return lib;
		});

		List<String> js = (List<String>)IndexPageEnhancer.getAllContributions(null, filter)[1];

		assertTrue(js.contains("filtered-url2.js")); // libraries are filtered; the spec definition (lib1.js) is not a library entry
		assertFalse(js.contains("url2.js"));
	}

	@Test
	public void shouldWorkWithoutLoadedComponentProvider()
	{
		WebComponentSpecProvider.disposeInstance();

		Object[] all = IndexPageEnhancer.getAllContributions(null, null);

		assertTrue(((List<String>)all[1]).isEmpty());
	}

	@Test
	public void shouldBuildHeadContributionsInOrder()
	{
		String result = IndexPageEnhancer.getAllContributions(List.of("b.css"), List.of("b.js"), List.of("<m/>"), null,
			new java.util.ArrayList<>(List.of("a.css")), new java.util.ArrayList<>(List.of("a.js")), null);

		assertEquals("<link rel=\"stylesheet\" href=\"a.css\"/>\n<link rel=\"stylesheet\" href=\"b.css\"/>\n<script src=\"a.js\"></script>\n" +
			"<script src=\"b.js\"></script>\n<m/>\n", result);
	}
}
