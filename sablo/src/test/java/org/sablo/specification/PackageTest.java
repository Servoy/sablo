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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sablo.specification.Package.DirPackageReader;
import org.sablo.specification.Package.IPackageReader;
import org.sablo.specification.Package.JarServletContextReader;
import org.sablo.specification.Package.WarURLPackageReader;
import org.sablo.specification.Package.ZipPackageReader;

import jakarta.servlet.ServletContext;

/**
 * Unit tests for {@link Package} and its package readers (directory, zip, servlet-context jar and war readers). The file based readers are tested with real
 * files in a temporary folder, the servlet based ones with a mocked {@link ServletContext}.
 */
@SuppressWarnings("nls")
public class PackageTest
{
	private static final String MANIFEST_MAIN = "Manifest-Version: 1.0\n" + //
		"Bundle-SymbolicName: pkgname;singleton:=true\n" + //
		"Bundle-Name: Package Display Name\n" + //
		"Bundle-Version: 1.2.3\n";

	private static final String COMPONENT_MANIFEST = MANIFEST_MAIN + "\nName: comp.spec\nWeb-Component: true\n\n";
	private static final String COMPONENT_SPEC = "{\"name\":\"comp\",\"definition\":\"pkgname/comp.js\",\"model\":{\"text\":\"string\"}}";

	@TempDir
	Path tmp;

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// helpers

	private Path write(Path dir, String relativePath, String content) throws IOException
	{
		Path file = dir.resolve(relativePath);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content, StandardCharsets.UTF_8);
		return file;
	}

	/** Creates a package directory 'pkg' (so the folder name is a known fallback package name) with the given manifest content and the component spec files. */
	private Path componentDir(String manifest) throws IOException
	{
		Path dir = tmp.resolve("pkg");
		write(dir, "META-INF/MANIFEST.MF", manifest);
		write(dir, "comp.spec", COMPONENT_SPEC);
		write(dir, "comp.js", "// comp");
		return dir;
	}

	private Path zip(String name, String manifestOrNull, String... pathAndContentPairs) throws IOException
	{
		Path zipFile = tmp.resolve(name);
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zipFile)))
		{
			if (manifestOrNull != null)
			{
				out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
				out.write(manifestOrNull.getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
			}
			for (int i = 0; i < pathAndContentPairs.length; i += 2)
			{
				out.putNextEntry(new ZipEntry(pathAndContentPairs[i]));
				out.write(pathAndContentPairs[i + 1].getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
			}
		}
		return zipFile;
	}

	private byte[] jar(String manifest) throws IOException
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (JarOutputStream out = new JarOutputStream(bytes, new Manifest(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)))))
		{
			out.putNextEntry(new ZipEntry("comp.spec"));
			out.write(COMPONENT_SPEC.getBytes(StandardCharsets.UTF_8));
			out.closeEntry();
		}
		return bytes.toByteArray();
	}

	private static Manifest manifest(String content) throws IOException
	{
		return new Manifest(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// static helpers

	@Test
	public void shouldStripBundleDirectivesFromPackageName() throws Exception
	{
		assertEquals("pkgname", Package.getPackageName(manifest(MANIFEST_MAIN)));
		assertEquals("plain", Package.getPackageName(manifest("Manifest-Version: 1.0\nBundle-SymbolicName: plain\n")));
		assertNull(Package.getPackageName(manifest("Manifest-Version: 1.0\n")));
		assertNull(Package.getPackageName(null));
	}

	@Test
	public void shouldReadDisplayNameFromBundleName() throws Exception
	{
		assertEquals("Package Display Name", Package.getPackageDisplayname(manifest(MANIFEST_MAIN)));
		assertNull(Package.getPackageDisplayname(manifest("Manifest-Version: 1.0\n")));
		assertNull(Package.getPackageDisplayname(null));
	}

	@Test
	public void shouldDeterminePackageTypeFromAttributeOrFirstEntry() throws Exception
	{
		assertEquals("Custom-Type", Package.getPackageType(manifest("Manifest-Version: 1.0\nPackage-Type: Custom-Type\n")));
		assertEquals(IPackageReader.WEB_SERVICE, Package.getPackageType(manifest("Manifest-Version: 1.0\n\nName: a.spec\nWeb-Service: true\n\n")));
		assertEquals(IPackageReader.WEB_COMPONENT, Package.getPackageType(manifest("Manifest-Version: 1.0\n\nName: a.spec\nWeb-Component: true\n\n")));
		assertEquals(IPackageReader.WEB_LAYOUT, Package.getPackageType(manifest("Manifest-Version: 1.0\n\nName: a.spec\nWeb-Layout: true\n\n")));
		assertNull(Package.getPackageType(manifest("Manifest-Version: 1.0\n\nName: a.spec\nWeb-Component: false\n\n")));
		assertNull(Package.getPackageType(manifest("Manifest-Version: 1.0\n")));
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// Package itself

	@Test
	public void shouldNotCreatePackageWithoutReader()
	{
		assertThrows(NullPointerException.class, () -> new Package(null));
	}

	@Test
	public void shouldDelegateNamesToReaderAndDropItOnDispose() throws Exception
	{
		Package pkg = new Package(new DirPackageReader(componentDir(COMPONENT_MANIFEST).toFile()));

		assertEquals("pkgname", pkg.getPackageName());
		assertEquals(new File(tmp.toFile(), "pkg").getAbsolutePath(), pkg.getName());
		assertEquals("WebComponent-package: pkgname", pkg.toString());

		pkg.dispose();

		assertThrows(NullPointerException.class, pkg::getName);
	}

	@Test
	public void shouldReadWebComponentDescriptionsFromPackage() throws Exception
	{
		Package pkg = new Package(new DirPackageReader(componentDir(COMPONENT_MANIFEST).toFile()));

		PackageSpecification<WebObjectSpecification> specs = pkg.getWebObjectDescriptions(IPackageReader.WEB_COMPONENT, null);

		assertEquals("pkgname", specs.getPackageName());
		assertEquals("Package Display Name", specs.getPackageDisplayname());
		assertEquals(1, specs.getSpecifications().size());
		WebObjectSpecification comp = specs.getSpecification("comp");
		assertNotNull(comp);
		assertNotNull(comp.getSpecURL());
		assertNotNull(comp.getDefinitionURL()); // 'pkgname/comp.js' definition is resolved relative to the package
	}

	@Test
	public void shouldFindNothingForOtherEntryType() throws Exception
	{
		Package pkg = new Package(new DirPackageReader(componentDir(COMPONENT_MANIFEST).toFile()));

		assertTrue(pkg.getWebObjectDescriptions(IPackageReader.WEB_SERVICE, null).getSpecifications().isEmpty());
	}

	@Test
	public void shouldReportErrorAndContinueWhenSpecFileCannotBeRead() throws Exception
	{
		String manifest = MANIFEST_MAIN + "\nName: comp.spec\nWeb-Component: true\n\nName: missing.spec\nWeb-Component: true\n\n";
		DirPackageReader reader = spy(new DirPackageReader(componentDir(manifest).toFile()));

		PackageSpecification<WebObjectSpecification> specs = new Package(reader).getWebObjectDescriptions(IPackageReader.WEB_COMPONENT, null);

		assertEquals(1, specs.getSpecifications().size());
		assertNotNull(specs.getSpecification("comp"));
		verify(reader).reportError(eq("missing.spec"), any(Exception.class));
	}

	@Test
	public void shouldReportErrorWhenSpecFileContentIsNotAvailable() throws Exception
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getManifest()).thenReturn(manifest(COMPONENT_MANIFEST));
		when(reader.getPackageName()).thenReturn("pkgname");
		when(reader.readTextFile(eq("comp.spec"), any())).thenReturn(null);

		PackageSpecification<WebObjectSpecification> specs = new Package(reader).getWebObjectDescriptions(IPackageReader.WEB_COMPONENT, null);

		assertTrue(specs.getSpecifications().isEmpty());
		verify(reader).reportError(eq("META-INF/MANIFEST.MF"), any(RuntimeException.class));
	}

	@Test
	public void shouldReturnEmptyDescriptionsWhenReaderHasNoManifest() throws Exception
	{
		IPackageReader reader = mock(IPackageReader.class);
		when(reader.getPackageName()).thenReturn("pkgname");

		PackageSpecification<WebObjectSpecification> specs = new Package(reader).getWebObjectDescriptions(IPackageReader.WEB_COMPONENT, null);

		assertTrue(specs.getSpecifications().isEmpty());
		assertEquals("pkgname", specs.getPackageDisplayname()); // falls back to the package name when there is no display name
		assertTrue(new Package(reader).getLayoutDescriptions().getSpecifications().isEmpty());
	}

	@Test
	public void shouldReadLayoutsFromBothWebLayoutAndLegacyWebCompositeEntries() throws Exception
	{
		Path dir = tmp.resolve("pkg");
		write(dir, "META-INF/MANIFEST.MF", MANIFEST_MAIN + "\nName: row.spec\nWeb-Layout: true\n\nName: legacy.spec\nWeb-Composite: true\n\n");
		write(dir, "row.spec", "{\"name\":\"row\",\"contains\":[\"col\"]}");
		write(dir, "legacy.spec", "{\"name\":\"legacy\"}");

		PackageSpecification<WebLayoutSpecification> layouts = new Package(new DirPackageReader(dir.toFile())).getLayoutDescriptions();

		assertEquals(2, layouts.getSpecifications().size());
		assertEquals(java.util.List.of("col"), layouts.getSpecification("row").getAllowedChildren());
		assertNotNull(layouts.getSpecification("legacy"));
		assertNotNull(layouts.getSpecification("row").getSpecURL());
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// DirPackageReader

	@Test
	public void shouldRefuseDirectoryReaderOnNonDirectory() throws Exception
	{
		File file = write(tmp, "file.txt", "x").toFile();

		assertThrows(IllegalArgumentException.class, () -> new DirPackageReader(file));
	}

	@Test
	public void shouldReadPackageInfoFromDirectoryManifest() throws Exception
	{
		File dir = componentDir(COMPONENT_MANIFEST).toFile();
		DirPackageReader reader = new DirPackageReader(dir);

		assertEquals("pkgname", reader.getPackageName());
		assertEquals("Package Display Name", reader.getPackageDisplayname());
		assertEquals("1.2.3", reader.getVersion());
		assertEquals(IPackageReader.WEB_COMPONENT, reader.getPackageType());
		assertEquals(dir.getAbsolutePath(), reader.getName());
		assertSame(dir, reader.getResource());
		assertEquals(dir.toURI().toURL(), reader.getPackageURL());
		assertEquals("DirPackage: " + dir.getAbsolutePath(), reader.toString());
	}

	@Test
	public void shouldFallBackToFolderNameWithoutManifestInfo() throws Exception
	{
		File dir = componentDir("Manifest-Version: 1.0\n").toFile();
		DirPackageReader reader = new DirPackageReader(dir);

		assertEquals("pkg", reader.getPackageName());
		assertEquals("pkg", reader.getPackageDisplayname());
		assertNull(reader.getVersion());
		assertNull(reader.getPackageType());
	}

	@Test
	public void shouldSurviveMissingManifestFileInDirectory() throws Exception
	{
		Path dir = Files.createDirectories(tmp.resolve("nomanifest"));
		DirPackageReader reader = new DirPackageReader(dir.toFile());

		assertThrows(IOException.class, reader::getManifest);
		assertEquals("nomanifest", reader.getPackageName());
		assertNull(reader.getVersion());
		assertNull(reader.getPackageType());
	}

	@Test
	public void shouldReadTextFilesAndResolveUrlsInDirectory() throws Exception
	{
		DirPackageReader reader = new DirPackageReader(componentDir(COMPONENT_MANIFEST).toFile());

		assertEquals(COMPONENT_SPEC, reader.readTextFile("comp.spec", StandardCharsets.UTF_8));
		assertThrows(IOException.class, () -> reader.readTextFile("nope.txt", StandardCharsets.UTF_8));
		assertNotNull(reader.getUrlForPath("comp.js"));
		assertNull(reader.getUrlForPath("nope.js"));
	}

	@Test
	public void shouldCompareDirectoryReadersByDirectory() throws Exception
	{
		File dir = componentDir(COMPONENT_MANIFEST).toFile();

		assertEquals(new DirPackageReader(dir), new DirPackageReader(dir));
		assertEquals(new DirPackageReader(dir).hashCode(), new DirPackageReader(dir).hashCode());
		assertNotEquals(new DirPackageReader(dir), new DirPackageReader(Files.createDirectories(tmp.resolve("other")).toFile()));
		assertNotEquals(new DirPackageReader(dir), "not a reader");
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// ZipPackageReader

	@Test
	public void shouldReadPackageInfoFromZipManifest() throws Exception
	{
		Path zipFile = zip("my-zip.zip", COMPONENT_MANIFEST, "comp.spec", COMPONENT_SPEC);
		ZipPackageReader reader = new ZipPackageReader(zipFile.toFile(), "my-zip.zip");

		assertEquals("pkgname", reader.getPackageName());
		assertEquals("Package Display Name", reader.getPackageDisplayname());
		assertEquals("1.2.3", reader.getVersion());
		assertEquals(IPackageReader.WEB_COMPONENT, reader.getPackageType());
		assertEquals("my-zip.zip", reader.getName());
		assertEquals(zipFile.toFile(), reader.getResource());
		assertEquals(zipFile.toUri().toURL(), reader.getPackageURL());
		assertEquals("ZipPackage: " + zipFile, reader.toString());
	}

	@Test
	public void shouldUseEmptyManifestAndFileNameWhenZipHasNoManifest() throws Exception
	{
		Path zipFile = zip("no-manifest.zip", null, "comp.spec", COMPONENT_SPEC);
		ZipPackageReader reader = new ZipPackageReader(zipFile.toFile(), "no-manifest.zip");

		assertNotNull(reader.getManifest());
		assertEquals("no-manifest", reader.getPackageName());
		assertEquals("no-manifest", reader.getPackageDisplayname());
		assertNull(reader.getVersion());
		assertNull(reader.getPackageType());
	}

	@Test
	public void shouldReadTextFilesAndResolveUrlsInZip() throws Exception
	{
		Path zipFile = zip("z.zip", COMPONENT_MANIFEST, "comp.spec", COMPONENT_SPEC, "dir/a.js", "// a");
		ZipPackageReader reader = new ZipPackageReader(zipFile.toFile(), "z.zip");

		assertEquals(COMPONENT_SPEC, reader.readTextFile("comp.spec", StandardCharsets.UTF_8));
		assertNull(reader.readTextFile("nope.txt", StandardCharsets.UTF_8));
		// with and without leading slash the same entry is found, the url points inside the zip
		URL expected = new URL("jar:" + zipFile.toFile().toURI() + "!/dir/a.js");
		assertEquals(expected.toExternalForm(), reader.getUrlForPath("dir/a.js").toExternalForm());
		assertEquals(expected.toExternalForm(), reader.getUrlForPath("/dir/a.js").toExternalForm());
		assertNull(reader.getUrlForPath("dir/nope.js"));
	}

	@Test
	public void shouldCompareZipReadersByFile() throws Exception
	{
		Path zipFile = zip("z.zip", COMPONENT_MANIFEST);
		Path other = zip("other.zip", COMPONENT_MANIFEST);

		assertEquals(new ZipPackageReader(zipFile.toFile(), "a"), new ZipPackageReader(zipFile.toFile(), "b"));
		assertEquals(new ZipPackageReader(zipFile.toFile(), "a").hashCode(), new ZipPackageReader(zipFile.toFile(), "b").hashCode());
		assertNotEquals(new ZipPackageReader(zipFile.toFile(), "a"), new ZipPackageReader(other.toFile(), "a"));
		assertNotEquals(new ZipPackageReader(zipFile.toFile(), "a"), "not a reader");
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// JarServletContextReader

	private ServletContext servletContextWithJar(String resourcePath, byte[] jarBytes)
	{
		ServletContext context = mock(ServletContext.class);
		when(context.getResourceAsStream(resourcePath)).thenAnswer(invocation -> new ByteArrayInputStream(jarBytes));
		return context;
	}

	@Test
	public void shouldReadPackageInfoFromJarInServletContext() throws Exception
	{
		String path = "/WEB-INF/lib/some-package.jar";
		JarServletContextReader reader = new JarServletContextReader(servletContextWithJar(path, jar(COMPONENT_MANIFEST)), path);

		assertEquals(path, reader.getName());
		assertEquals("pkgname", reader.getPackageName());
		assertEquals("Package Display Name", reader.getPackageDisplayname());
		assertEquals("1.2.3", reader.getVersion());
		assertEquals(IPackageReader.WEB_COMPONENT, reader.getPackageType());
		assertNull(reader.getResource());
		assertEquals("JarPackage: " + path, reader.toString());
	}

	@Test
	public void shouldFallBackToJarFileNameWhenManifestHasNoSymbolicName() throws Exception
	{
		String path = "/WEB-INF/lib/some-package.jar";
		JarServletContextReader reader = new JarServletContextReader(servletContextWithJar(path, jar("Manifest-Version: 1.0\n")), path);

		assertEquals("some-package", reader.getPackageName());
		assertEquals("some-package", reader.getPackageDisplayname());
	}

	@Test
	public void shouldResolveJarContentThroughServletContext() throws Exception
	{
		String path = "/WEB-INF/lib/some-package.jar";
		ServletContext context = servletContextWithJar(path, jar(COMPONENT_MANIFEST));
		URL absolute = new URL("http://localhost/abs.js");
		URL relative = new URL("http://localhost/pkgname/rel.js");
		when(context.getResource("/abs.js")).thenReturn(absolute);
		when(context.getResource("/pkgname/rel.js")).thenReturn(relative);
		when(context.getResource(path)).thenReturn(absolute);
		when(context.getResourceAsStream("/file.txt")).thenAnswer(invocation -> new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
		JarServletContextReader reader = new JarServletContextReader(context, path);

		assertSame(absolute, reader.getUrlForPath("/abs.js"));
		assertSame(relative, reader.getUrlForPath("rel.js")); // relative paths are looked up below the package name
		assertSame(absolute, reader.getPackageURL());
		assertEquals("hello", reader.readTextFile("file.txt", StandardCharsets.UTF_8));
		assertEquals("hello", reader.readTextFile("/file.txt", StandardCharsets.UTF_8));
		assertNull(reader.readTextFile("missing.txt", StandardCharsets.UTF_8));
	}

	@Test
	public void shouldCompareJarReadersByResourcePath() throws Exception
	{
		ServletContext context = mock(ServletContext.class);

		assertEquals(new JarServletContextReader(context, "/a.jar"), new JarServletContextReader(context, "/a.jar"));
		assertEquals(new JarServletContextReader(context, "/a.jar").hashCode(), new JarServletContextReader(context, "/a.jar").hashCode());
		assertNotEquals(new JarServletContextReader(context, "/a.jar"), new JarServletContextReader(context, "/b.jar"));
		assertNotEquals(new JarServletContextReader(context, "/a.jar"), "not a reader");
	}

	// ---------------------------------------------------------------------------------------------------------------------------------------
	// WarURLPackageReader

	private ServletContext warContext(Path dir, String webObjectsPropertiesOrNull) throws Exception
	{
		ServletContext context = mock(ServletContext.class);
		when(context.getResource("pkg/META-INF/MANIFEST.MF")).thenReturn(dir.resolve("META-INF/MANIFEST.MF").toUri().toURL());
		when(context.getResource("pkg/comp.spec")).thenReturn(dir.resolve("comp.spec").toUri().toURL());
		if (webObjectsPropertiesOrNull != null)
		{
			Path props = write(tmp, "WEB-INF/exported_web_objects.properties", webObjectsPropertiesOrNull);
			when(context.getResource("/WEB-INF/exported_web_objects.properties")).thenReturn(props.toUri().toURL());
			when(context.getResourceAsStream("/WEB-INF/exported_web_objects.properties")).thenAnswer(invocation -> Files.newInputStream(props));
		}
		return context;
	}

	@Test
	public void shouldRefuseWarReaderWithoutManifest() throws Exception
	{
		ServletContext context = mock(ServletContext.class);

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new WarURLPackageReader(context, "pkg"));

		assertTrue(e.getMessage().contains("pkg/META-INF/MANIFEST.MF"));
	}

	@Test
	public void shouldReadPackageInfoFromWarFolder() throws Exception
	{
		Path dir = componentDir(COMPONENT_MANIFEST);
		WarURLPackageReader reader = new WarURLPackageReader(warContext(dir, null), "pkg"); // trailing slash is added when missing

		assertEquals("pkg", reader.getPackageName()); // from the folder name, not from the manifest
		assertEquals("Package Display Name", reader.getPackageDisplayname());
		assertEquals("1.2.3", reader.getVersion());
		assertEquals(IPackageReader.WEB_COMPONENT, reader.getPackageType());
		assertEquals(dir.resolve("META-INF/MANIFEST.MF").toUri().toURL().toExternalForm(), reader.getName());
		assertNull(reader.getPackageURL());
		assertNull(reader.getResource());
		assertEquals("WarURLPackage: " + dir.resolve("META-INF/MANIFEST.MF").toUri().toURL(), reader.toString());
	}

	@Test
	public void shouldFallBackToPackageNameForWarDisplayName() throws Exception
	{
		Path dir = componentDir("Manifest-Version: 1.0\n");
		WarURLPackageReader reader = new WarURLPackageReader(warContext(dir, null), "pkg/");

		assertEquals("pkg", reader.getPackageDisplayname());
		assertNull(reader.getVersion());
	}

	@Test
	public void shouldReadTextFilesFromWarFolder() throws Exception
	{
		WarURLPackageReader reader = new WarURLPackageReader(warContext(componentDir(COMPONENT_MANIFEST), null), "pkg");

		assertEquals(COMPONENT_SPEC, reader.readTextFile("comp.spec", StandardCharsets.UTF_8));
		assertNull(reader.readTextFile("nope.txt", StandardCharsets.UTF_8));
		assertNotNull(reader.getUrlForPath("comp.spec"));
	}

	@Test
	public void shouldFilterWebObjectsThatAreNotExported() throws Exception
	{
		WarURLPackageReader reader = new WarURLPackageReader(warContext(componentDir(COMPONENT_MANIFEST), "usedWebObjects=comp,other\n"), "pkg");
		WebObjectSpecification used = mock(WebObjectSpecification.class);
		when(used.getName()).thenReturn("comp");
		WebObjectSpecification unused = mock(WebObjectSpecification.class);
		when(unused.getName()).thenReturn("not-exported");

		assertFalse(reader.filter(used));
		assertTrue(reader.filter(unused));
	}

	@Test
	public void shouldNotFilterWithoutExportedWebObjectsFile() throws Exception
	{
		WarURLPackageReader reader = new WarURLPackageReader(warContext(componentDir(COMPONENT_MANIFEST), null), "pkg");
		WebObjectSpecification spec = mock(WebObjectSpecification.class);
		when(spec.getName()).thenReturn("anything");

		assertFalse(reader.filter(spec));
	}

	@Test
	public void shouldFailWhenExportedWebObjectsFileIsInvalid() throws Exception
	{
		ServletContext context = warContext(componentDir(COMPONENT_MANIFEST), "nothing.useful=here\n"); // 'usedWebObjects' key is missing

		assertThrows(IllegalArgumentException.class, () -> new WarURLPackageReader(context, "pkg"));
	}

	@Test
	public void shouldLeaveOutNotExportedWebObjectsWhenReadingDescriptions() throws Exception
	{
		Path dir = componentDir(COMPONENT_MANIFEST);

		Package onlyOther = new Package(new WarURLPackageReader(warContext(dir, "usedWebObjects=other\n"), "pkg"));
		assertTrue(onlyOther.getWebObjectDescriptions(IPackageReader.WEB_COMPONENT, null).getSpecifications().isEmpty());

		Package withComp = new Package(new WarURLPackageReader(warContext(dir, "usedWebObjects=comp\n"), "pkg"));
		assertEquals(1, withComp.getWebObjectDescriptions(IPackageReader.WEB_COMPONENT, null).getSpecifications().size());
	}

	@Test
	public void shouldCompareWarReadersByManifestUrl() throws Exception
	{
		Path dir = componentDir(COMPONENT_MANIFEST);
		ServletContext context = warContext(dir, null);

		assertEquals(new WarURLPackageReader(context, "pkg"), new WarURLPackageReader(context, "pkg"));
		assertEquals(new WarURLPackageReader(context, "pkg").hashCode(), new WarURLPackageReader(context, "pkg").hashCode());
		assertNotEquals(new WarURLPackageReader(context, "pkg"), "not a reader");
	}

	@Test
	public void shouldReadFromStreamInHelper() throws Exception
	{
		// guards the jar() helper used above: the manifest must be the first entry so that a JarInputStream can find it
		try (InputStream in = new ByteArrayInputStream(jar(COMPONENT_MANIFEST)))
		{
			assertNotNull(new java.util.jar.JarInputStream(in).getManifest());
		}
	}
}
