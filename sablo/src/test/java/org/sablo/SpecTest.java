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

import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.WebObjectSpecification;

/**
 * @author acostescu
 */
@SuppressWarnings("nls")
@ExtendWith(MockitoExtension.class)
public class SpecTest
{

	@Mock
	private IPackageReader packageReaderMock;

	@BeforeAll
	public static void setUp() throws Exception
	{
	}

	@AfterAll
	public static void tearDown()
	{
	}

	@Test
	public void testScriptingServiceNames()
	{
		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		String property = "{name:'sample-testMe',definition:'/test.js'}";
		WebObjectSpecification spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-testMe", spec.getName());
		Assertions.assertEquals("sample-testMe", spec.getScriptingName());
		Assertions.assertEquals("sample-testMe", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_SERVICE);
		property = "{name:'sample-testMe',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-testMe", spec.getName());
		Assertions.assertEquals("sampleTestMe", spec.getScriptingName());
		Assertions.assertEquals("sample-testMe", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		property = "{name:'sample-testMe',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-testMe", spec.getName());
		Assertions.assertEquals("sample-testMe", spec.getScriptingName());
		Assertions.assertEquals("sample-testMe", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_COMPONENT);
		property = "{name:'sample-TestMe',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-TestMe", spec.getName());
		Assertions.assertEquals("sample-TestMe", spec.getScriptingName());
		Assertions.assertEquals("sample-TestMe", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_SERVICE);
		property = "{name:'sample-testMe',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-testMe", spec.getName());
		Assertions.assertEquals("sampleTestMe", spec.getScriptingName());
		Assertions.assertEquals("sample-testMe", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_SERVICE);
		property = "{name:'sample-TestMe',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-TestMe", spec.getName());
		Assertions.assertEquals("sampleTestMe", spec.getScriptingName());
		Assertions.assertEquals("sample-TestMe", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_SERVICE);
		property = "{name:'sample-t',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-t", spec.getName());
		Assertions.assertEquals("sampleT", spec.getScriptingName());
		Assertions.assertEquals("sample-t", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());

		when(packageReaderMock.getPackageType()).thenReturn(IPackageReader.WEB_SERVICE);
		property = "{name:'sample-Ti-Ra-no',definition:'/test.js'}";
		spec = WebObjectSpecification.parseSpec(property, "sample", packageReaderMock, null);
		Assertions.assertEquals("sample-Ti-Ra-no", spec.getName());
		Assertions.assertEquals("sampleTiRaNo", spec.getScriptingName());
		Assertions.assertEquals("sample-Ti-Ra-no", spec.getDisplayName());
		Assertions.assertEquals("sample", spec.getPackageName());
	}

}
