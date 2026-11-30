/*******************************************************************************
 * Copyright (c) 2026 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Group AG - initial API and implementation
 *******************************************************************************/
package com.avaloq.tools.ddk.check.core.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.eclipse.emf.common.notify.Adapter;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.xtext.EcoreUtil2;
import org.eclipse.xtext.common.types.JvmType;
import org.eclipse.xtext.resource.XtextResourceSet;
import org.eclipse.xtext.resource.persistence.StorageAwareResource;
import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.extensions.InjectionExtension;
import org.eclipse.xtext.util.CancelIndicator;
import org.eclipse.xtext.xbase.compiler.DocumentationAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.avaloq.tools.ddk.check.core.test.util.RegistryIsolatingCheckInjectorProvider;
import com.avaloq.tools.ddk.check.resource.CheckBatchLinkableResourceStorageWritable;
import com.google.inject.Inject;
import com.google.inject.Injector;


/**
 * Tests that the text inferred for a check catalog does not depend on the line separator of the platform.
 */
@InjectWith(RegistryIsolatingCheckInjectorProvider.class)
@ExtendWith(InjectionExtension.class)
@SuppressWarnings("nls")
public class CheckLineSeparatorTest {

  private static final String MODEL_PATH = "storage/StorageChecks";
  private static final String RESOURCE_URI = "StorageChecks.check";

  @Inject
  private Injector injector;

  private StorageAwareResource loadSource() throws IOException {
    XtextResourceSet resourceSet = injector.getInstance(XtextResourceSet.class);
    StorageAwareResource resource = (StorageAwareResource) resourceSet.createResource(URI.createURI(RESOURCE_URI));
    try (InputStream in = CheckLineSeparatorTest.class.getResourceAsStream(MODEL_PATH)) {
      assertNotNull(in, "Test model must be available");
      resource.load(in, null);
    }
    EcoreUtil2.resolveLazyCrossReferences(resource, CancelIndicator.NullImpl);
    assertTrue(resource.getContents().stream().anyMatch(JvmType.class::isInstance), "Source resource should contain an inferred JVM model");
    return resource;
  }

  private static String separator() {
    return "line.separator=" + System.lineSeparator().replace("\r", "\\r").replace("\n", "\\n");
  }

  @Test
  void testInferredDocumentationHasNoCarriageReturn() throws IOException {
    List<String> documentation = new ArrayList<>();
    loadSource().getAllContents().forEachRemaining((final EObject object) -> {
      for (Adapter adapter : object.eAdapters()) {
        if (adapter instanceof DocumentationAdapter documentationAdapter && documentationAdapter.getDocumentation() != null) {
          documentation.add(documentationAdapter.getDocumentation());
        }
      }
    });
    assertTrue(documentation.stream().anyMatch(d -> d.contains("Get map of issue code to label")), "Inferred documentation should be found: " + documentation);
    long withCarriageReturn = documentation.stream().filter(d -> d.contains("\r")).count();
    assertFalse(withCarriageReturn > 0, withCarriageReturn + " of " + documentation.size() + " inferred documentation strings contain carriage returns ("
        + separator() + ")");
  }

  @Test
  void testBinaryModelHasNoWindowsLineBreak() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    new CheckBatchLinkableResourceStorageWritable(out, false).writeResource(loadSource());
    ByteArrayOutputStream contents = new ByteArrayOutputStream();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if ("emf-contents".equals(entry.getName())) {
          zip.transferTo(contents);
        }
      }
    }
    String text = contents.toString(StandardCharsets.ISO_8859_1);
    assertFalse(text.isEmpty(), "The binary model should have contents");
    assertFalse(text.contains("\r\n"), "The contents of the binary model contain CRLF sequences (" + separator() + ")");
  }

}
