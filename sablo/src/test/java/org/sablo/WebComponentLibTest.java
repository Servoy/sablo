/*
 * Copyright (C) 2014 Servoy BV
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

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.WebComponentSpecProvider;
import org.sablo.specification.WebServiceSpecProvider;

/**
 * @author jcompagner
 *
 */
public class WebComponentLibTest
{

	/**
	 * @throws java.lang.Exception
	 */
	@BeforeAll
	public static void setUp() throws Exception
	{
		InputStream is = WebComponentLibTest.class.getResourceAsStream("lib.manifest");
		byte[] bytes = new byte[is.available()];
		is.read(bytes);
		String manifest = new String(bytes);
		is.close();

		HashMap<String, String> components = new HashMap<>();
		is = WebComponentLibTest.class.getResourceAsStream("lib1.spec");
		bytes = new byte[is.available()];
		is.read(bytes);
		String comp = new String(bytes);
		is.close();

		components.put("lib1.spec", comp);

		is = WebComponentLibTest.class.getResourceAsStream("lib2.spec");
		bytes = new byte[is.available()];
		is.read(bytes);
		comp = new String(bytes);
		is.close();

		components.put("lib2.spec", comp);

		WebComponentSpecProvider.init(new IPackageReader[] { new InMemPackageReader(manifest, components) }, null);

		WebServiceSpecProvider.init(new IPackageReader[0]);
	}

	@AfterAll
	public static void tearDown()
	{
		WebComponentSpecProvider.disposeInstance();
	}

	@Test
	public void testLibVersion()
	{
		Object[] all = IndexPageEnhancer.getAllContributions(null, null);
		List<String> allCSSContributions = (List<String>)all[0];
		List<String> allJSContributions = (List<String>)all[1];
		Assertions.assertTrue(allJSContributions.contains("lib1.js"));
		Assertions.assertTrue(allJSContributions.contains("lib2.js"));
		Assertions.assertTrue(allJSContributions.contains("url2.js"));
		Assertions.assertTrue(allCSSContributions.contains("url2.css"));
		Assertions.assertFalse(allJSContributions.contains("url1.js"));

		// the below test is invalid, as there is no guarantee on the order of the lib1 and lib2 loading order,
		// they are loaded during the read of the manifest, but the manifest does not guarantee order of entries (it stores them as hashmap)
		//Assertions.assertTrue(allContributions.indexOf("b.js") < allContributions.indexOf("url2.js"));

		Assertions.assertTrue(allJSContributions.indexOf("url2.js") < allJSContributions.indexOf("a.js"));
	}
}
