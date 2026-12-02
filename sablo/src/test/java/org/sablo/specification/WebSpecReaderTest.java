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

package org.sablo.specification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sablo.specification.Package.DuplicateEntityException;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.SpecReloadSubject.ISpecReloadListener;

/**
 * Unit tests for {@link WebSpecReader}: loading the packages, adding and removing packages later on, what happens with duplicate packages and duplicate
 * specs, and which spec reload listeners are told about it. The packages are in memory fakes; two of them use real files to tell a project (directory)
 * from a zip (file).
 */
@SuppressWarnings("nls")
public class WebSpecReaderTest
{
	@TempDir
	File tmp;

	private final SpecReloadSubject subject = new SpecReloadSubject();

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// a fake package

	private static class FakePackage implements IPackageReader
	{
		final String name; // the name of the reader, and also the name of the package unless a test changes it
		final String packageName;
		final String version;
		final Map<String, String> files = new HashMap<>();
		final StringBuilder manifestEntries = new StringBuilder();
		final List<Exception> reportedErrors = new ArrayList<>();
		int clearErrorCalls;
		File resource;
		boolean failToReadManifest;

		FakePackage(String packageName, String version)
		{
			this(packageName, packageName, version);
		}

		FakePackage(String name, String packageName, String version)
		{
			this.name = name;
			this.packageName = packageName;
			this.version = version;
		}

		FakePackage withComponent(String specName)
		{
			manifestEntries.append("Name: ").append(specName).append(".spec\nWeb-Component: true\n\n");
			files.put(specName + ".spec", "{\"name\":\"" + specName + "\",\"model\":{\"text\":\"string\"}}");
			return this;
		}

		FakePackage withLayout(String specName)
		{
			manifestEntries.append("Name: ").append(specName).append(".spec\nWeb-Layout: true\n\n");
			files.put(specName + ".spec", "{\"name\":\"" + specName + "\"}");
			return this;
		}

		FakePackage withResource(File resource)
		{
			this.resource = resource;
			return this;
		}

		@Override
		public String getName()
		{
			return name;
		}

		@Override
		public String getPackageName()
		{
			return packageName;
		}

		@Override
		public String getPackageDisplayname()
		{
			return packageName + " display name";
		}

		@Override
		public String getVersion()
		{
			return version;
		}

		@Override
		public Manifest getManifest() throws IOException
		{
			if (failToReadManifest) throw new IOException("expected by the test");
			String text = "Manifest-Version: 1.0\nBundle-SymbolicName: " + packageName + "\nBundle-Name: " + packageName + " display name\nBundle-Version: " +
				version + "\n\n" + manifestEntries;
			return new Manifest(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
		}

		@Override
		public String readTextFile(String path, Charset charset)
		{
			return files.get(path);
		}

		@Override
		public URL getUrlForPath(String path) throws MalformedURLException
		{
			return URI.create("http://localhost/" + packageName + "/" + path).toURL();
		}

		@Override
		public URL getPackageURL()
		{
			return null;
		}

		@Override
		public void reportError(String specpath, Exception e)
		{
			reportedErrors.add(e);
		}

		@Override
		public void clearError()
		{
			clearErrorCalls++;
		}

		@Override
		public String getPackageType()
		{
			return IPackageReader.WEB_COMPONENT;
		}

		@Override
		public File getResource()
		{
			return resource;
		}
	}

	private WebSpecReader reader(FakePackage... packages)
	{
		return new WebSpecReader(packages, IPackageReader.WEB_COMPONENT, subject, null);
	}

	private static List<IPackageReader> list(IPackageReader... readers)
	{
		return new ArrayList<>(List.of(readers));
	}

	private static boolean hasDuplicateError(FakePackage fake)
	{
		return fake.reportedErrors.stream().anyMatch(DuplicateEntityException.class::isInstance);
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// loading

	@Test
	public void shouldLoadSpecsAndLayoutsOfAllPackages()
	{
		WebSpecReader reader = reader(new FakePackage("pkgA", "1").withComponent("compA").withLayout("rowA"), new FakePackage("pkgB", "1").withComponent("compB"));

		SpecProviderState state = reader.getSpecProviderState();

		assertNotNull(state.getWebObjectSpecification("compA"));
		assertNotNull(state.getWebObjectSpecification("compB"));
		assertNull(state.getWebObjectSpecification("nope"));
		assertEquals(2, state.getAllWebObjectSpecifications().length);
		assertEquals(2, state.getWebObjectSpecifications().size());
		assertTrue(state.getLayoutSpecifications().containsKey("pkgA"));
		assertFalse(state.getLayoutSpecifications().containsKey("pkgB"));
		assertEquals(2, state.getAllPackageReaders().length);
	}

	@Test
	public void shouldHaveEmptyStateWithoutPackages()
	{
		WebSpecReader reader = reader();

		assertEquals(0, reader.getSpecProviderState().getAllWebObjectSpecifications().length);
		assertTrue(reader.getSpecProviderState().getLayoutSpecifications().isEmpty());
		assertTrue(reader.getLastLoadTimestamp() > 0);
	}

	@Test
	public void shouldGiveTheSameStateUntilSomethingChanges() throws Exception
	{
		FakePackage pkgA = new FakePackage("pkgA", "1").withComponent("compA");
		WebSpecReader reader = reader(pkgA);
		SpecProviderState first = reader.getSpecProviderState();

		assertSame(first, reader.getSpecProviderState());

		reader.updatePackages(list(), list(new FakePackage("pkgB", "1").withComponent("compB")));

		assertNotSame(first, reader.getSpecProviderState());
	}

	@Test
	public void shouldGiveTheClientSideTypeCacheOfTheReader()
	{
		WebSpecReader reader = reader(new FakePackage("pkgA", "1").withComponent("compA"));

		assertNotNull(reader.getClientSideTypeCache());
		assertSame(reader.getClientSideTypeCache(), reader.getClientSideTypeCache());
	}

	@Test
	public void shouldTellListenersAndRememberTimeWhenReloading()
	{
		FakePackage pkgA = new FakePackage("pkgA", "1").withComponent("compA");
		WebSpecReader reader = reader(pkgA);
		ISpecReloadListener global = mock(ISpecReloadListener.class);
		ISpecReloadListener forCompA = mock(ISpecReloadListener.class);
		ISpecReloadListener forGone = mock(ISpecReloadListener.class);
		subject.addSpecReloadListener(null, global);
		subject.addSpecReloadListener("compA", forCompA);
		subject.addSpecReloadListener("gone", forGone);
		long before = reader.getLastLoadTimestamp();

		reader.load();

		verify(global).webObjectSpecificationReloaded();
		verify(forCompA).webObjectSpecificationReloaded();
		verify(forGone).webObjectSpecificationReloaded(); // everybody is told that all specs were reloaded ...
		assertTrue(reader.getLastLoadTimestamp() >= before);
		reader.load();
		verify(forGone, times(1)).webObjectSpecificationReloaded(); // ... but listeners of specs that no longer exist are dropped after that
		verify(forCompA, times(2)).webObjectSpecificationReloaded();
	}

	@Test
	public void shouldSkipPackageThatCannotBeRead()
	{
		FakePackage broken = new FakePackage("broken", "1").withComponent("compBroken");
		broken.failToReadManifest = true;
		FakePackage good = new FakePackage("good", "1").withComponent("compGood");

		WebSpecReader reader = reader(broken, good);

		assertNull(reader.getSpecProviderState().getWebObjectSpecification("compBroken"));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("compGood")); // a broken package does not stop the others
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// duplicates

	@Test
	public void shouldReportDuplicateSpecNamesInDifferentPackages()
	{
		FakePackage first = new FakePackage("pkgA", "1").withComponent("same");
		FakePackage second = new FakePackage("pkgB", "1").withComponent("same");

		WebSpecReader reader = reader(first, second);

		assertTrue(hasDuplicateError(second));
		assertFalse(hasDuplicateError(first));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("same")); // the last one wins
		assertEquals("pkgB", reader.getSpecProviderState().getWebObjectSpecification("same").getPackageName());
	}

	@Test
	public void shouldReportDuplicateLayoutNamesInDifferentPackages()
	{
		FakePackage first = new FakePackage("pkgA", "1").withLayout("same");
		FakePackage second = new FakePackage("pkgB", "1").withLayout("same");

		reader(first, second);

		assertTrue(hasDuplicateError(second));
		assertFalse(hasDuplicateError(first));
	}

	@Test
	public void shouldReportPackagesWithTheSameNameAndKeepTheFirstOnesSpecs()
	{
		FakePackage first = new FakePackage("first-reader", "dup", "1").withComponent("fromFirst");
		FakePackage second = new FakePackage("second-reader", "dup", "2").withComponent("fromSecond");

		WebSpecReader reader = reader(first, second);

		assertTrue(hasDuplicateError(second));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("fromFirst"));
		assertNull(reader.getSpecProviderState().getWebObjectSpecification("fromSecond")); // the specs of a package name are cached only once
	}

	@Test
	public void shouldNotReportSamePackageWithSameVersionAsConflict() throws Exception
	{
		File zip1 = new File(tmp, "one.zip");
		File zip2 = new File(tmp, "two.zip");
		Files.writeString(zip1.toPath(), "x");
		Files.writeString(zip2.toPath(), "x");
		FakePackage first = new FakePackage("first-reader", "dup", "1.0").withComponent("comp").withResource(zip1);
		FakePackage second = new FakePackage("second-reader", "dup", "1.0").withComponent("comp").withResource(zip2);

		reader(first, second);

		assertFalse(hasDuplicateError(second));
	}

	@Test
	public void shouldReportSamePackageWithOtherVersionAsConflict() throws Exception
	{
		File zip1 = new File(tmp, "one.zip");
		File zip2 = new File(tmp, "two.zip");
		Files.writeString(zip1.toPath(), "x");
		Files.writeString(zip2.toPath(), "x");
		FakePackage first = new FakePackage("first-reader", "dup", "1.0").withComponent("comp").withResource(zip1);
		FakePackage second = new FakePackage("second-reader", "dup", "2.0").withComponent("comp").withResource(zip2);

		reader(first, second);

		assertTrue(hasDuplicateError(second));
	}

	@Test
	public void shouldPreferProjectOverZipWithTheSamePackageName() throws Exception
	{
		File zip = new File(tmp, "package.zip");
		Files.writeString(zip.toPath(), "x");
		File project = new File(tmp, "project");
		project.mkdir();
		FakePackage zipPackage = new FakePackage("dup", "dup", "1").withComponent("fromZip").withResource(zip);
		FakePackage projectPackage = new FakePackage("project-reader", "dup", "1").withComponent("fromProject").withResource(project);
		// the reader name of the zip is the package name, so the zip package can be found (by that name) in the caches to be removed
		WebSpecReader reader = reader(zipPackage, projectPackage);

		assertFalse(hasDuplicateError(projectPackage));
		assertNull(reader.getSpecProviderState().getWebObjectSpecification("fromZip"));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("fromProject"));
		assertEquals(List.of(projectPackage), List.of(reader.getSpecProviderState().getAllPackageReaders()));
	}

	@Test
	public void shouldKeepProjectWhenZipOfTheSamePackageIsLoadedAfterwards() throws Exception
	{
		File zip = new File(tmp, "package.zip");
		Files.writeString(zip.toPath(), "x");
		File project = new File(tmp, "project");
		project.mkdir();
		FakePackage projectPackage = new FakePackage("project-reader", "dup", "1").withComponent("fromProject").withResource(project);
		FakePackage zipPackage = new FakePackage("zip-reader", "dup", "1").withComponent("fromZip").withResource(zip);

		WebSpecReader reader = reader(projectPackage, zipPackage);

		assertFalse(hasDuplicateError(zipPackage));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("fromProject"));
		assertNull(reader.getSpecProviderState().getWebObjectSpecification("fromZip"));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// updating packages

	@Test
	public void shouldDoNothingWhenThereIsNothingToUpdate() throws Exception
	{
		WebSpecReader reader = reader(new FakePackage("pkgA", "1").withComponent("compA"));
		ISpecReloadListener global = mock(ISpecReloadListener.class);
		subject.addSpecReloadListener(null, global);
		SpecProviderState state = reader.getSpecProviderState();

		reader.updatePackages(list(), list());

		assertSame(state, reader.getSpecProviderState());
		verify(global, never()).webObjectSpecificationReloaded();
	}

	@Test
	public void shouldAddNewPackageAndTellGlobalListenersButNotListenersOfOtherSpecs()
	{
		WebSpecReader reader = reader(new FakePackage("pkgA", "1").withComponent("compA"));
		ISpecReloadListener global = mock(ISpecReloadListener.class);
		ISpecReloadListener forCompA = mock(ISpecReloadListener.class);
		subject.addSpecReloadListener(null, global);
		subject.addSpecReloadListener("compA", forCompA);

		reader.updatePackages(list(), list(new FakePackage("pkgB", "1").withComponent("compB").withLayout("rowB")));

		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("compA"));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("compB"));
		assertTrue(reader.getSpecProviderState().getLayoutSpecifications().containsKey("pkgB"));
		verify(global).webObjectSpecificationReloaded();
		verify(forCompA, never()).webObjectSpecificationReloaded(); // compA was neither removed nor reloaded
	}

	@Test
	public void shouldRemovePackageAndTellListenersOfItsSpecs()
	{
		FakePackage pkgA = new FakePackage("pkgA", "1").withComponent("compA").withLayout("rowA");
		FakePackage pkgB = new FakePackage("pkgB", "1").withComponent("compB");
		WebSpecReader reader = reader(pkgA, pkgB);
		reader.getClientSideTypeCache(); // nothing cached for compA yet, removing must not fail
		ISpecReloadListener forCompA = mock(ISpecReloadListener.class);
		ISpecReloadListener forCompB = mock(ISpecReloadListener.class);
		ISpecReloadListener forRowA = mock(ISpecReloadListener.class);
		subject.addSpecReloadListener("compA", forCompA);
		subject.addSpecReloadListener("compB", forCompB);
		subject.addSpecReloadListener("rowA", forRowA);

		reader.updatePackages(list(pkgA), list());

		assertNull(reader.getSpecProviderState().getWebObjectSpecification("compA"));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("compB"));
		assertFalse(reader.getSpecProviderState().getLayoutSpecifications().containsKey("pkgA"));
		assertEquals(List.of(pkgB), List.of(reader.getSpecProviderState().getAllPackageReaders()));
		verify(forCompA).webObjectSpecificationReloaded();
		verify(forRowA).webObjectSpecificationReloaded();
		verify(forCompB, never()).webObjectSpecificationReloaded();
	}

	@Test
	public void shouldDropListenersOfRemovedSpecsAfterTellingThem()
	{
		FakePackage pkgA = new FakePackage("pkgA", "1").withComponent("compA");
		WebSpecReader reader = reader(pkgA, new FakePackage("pkgB", "1").withComponent("compB"));
		ISpecReloadListener forCompA = mock(ISpecReloadListener.class);
		subject.addSpecReloadListener("compA", forCompA);

		reader.updatePackages(list(pkgA), list());
		reader.updatePackages(list(), list(new FakePackage("pkgC", "1").withComponent("compC"))); // a later reload does not tell it again

		verify(forCompA, times(1)).webObjectSpecificationReloaded();
	}

	@Test
	public void shouldIgnoreRemovalOfPackageThatWasNeverLoaded()
	{
		WebSpecReader reader = reader(new FakePackage("pkgA", "1").withComponent("compA"));

		reader.updatePackages(list(new FakePackage("unknown", "1")), list());

		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("compA"));
	}

	@Test
	public void shouldReloadOtherReaderOfThePackageThatIsRemoved()
	{
		FakePackage first = new FakePackage("first-reader", "dup", "1").withComponent("fromFirst");
		FakePackage second = new FakePackage("second-reader", "dup", "2").withComponent("fromSecond");
		WebSpecReader reader = reader(first, second);
		Collection<IPackageReader> toAdd = list();

		reader.updatePackages(list(first), toAdd);

		assertEquals(List.of(second), List.copyOf(toAdd)); // what was left of that package name is put back
		assertEquals(1, second.clearErrorCalls); // after clearing its error (it was the duplicate)
		assertNull(reader.getSpecProviderState().getWebObjectSpecification("fromFirst"));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("fromSecond"));
	}

	@Test
	public void shouldReplacePackageByRemovingAndAddingItInOneUpdate()
	{
		FakePackage old = new FakePackage("pkgA", "1").withComponent("compA");
		FakePackage replacement = new FakePackage("replacement-reader", "pkgA", "2").withComponent("compA2");
		WebSpecReader reader = reader(old);
		ISpecReloadListener forCompA = mock(ISpecReloadListener.class);
		subject.addSpecReloadListener("compA", forCompA);

		reader.updatePackages(list(old), list(replacement));

		assertNull(reader.getSpecProviderState().getWebObjectSpecification("compA"));
		assertNotNull(reader.getSpecProviderState().getWebObjectSpecification("compA2"));
		verify(forCompA).webObjectSpecificationReloaded();
		assertEquals(List.of(replacement), List.of(reader.getSpecProviderState().getAllPackageReaders()));
	}
}
