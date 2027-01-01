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
package com.avaloq.tools.ddk.xtext.resource.persistence;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.xtext.generator.IFileSystemAccessExtension3;
import org.eclipse.xtext.generator.InMemoryFileSystemAccess;
import org.eclipse.xtext.resource.persistence.StorageAwareResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;


/**
 * Tests {@link DirectLinkingResourceStorageFacade#prepareSaveResource(StorageAwareResource, IFileSystemAccessExtension3)}.
 */
@SuppressWarnings({"nls"})
public class PrepareSaveResourceTest {

  private static final String STORED_FILES = "stored files";
  private static final String SAVE_PREPARED = "save prepared";
  private static final String STORAGE_DELETED = "storage deleted";

  private static class TestFacade extends DirectLinkingResourceStorageFacade {
    @Override
    public boolean isStoreNodeModel() {
      return false;
    }
  }

  private static StorageAwareResource createResource(final DirectLinkingResourceStorageFacade facade, final boolean splitContents) {
    StorageAwareResource resource = ProxyModelAssociationsAdapterTest.createStorageAwareResource(facade, URI.createURI("memory:/source.mydsl"), splitContents);
    new ResourceSetImpl().getResources().add(resource);
    for (String name : new String[] {"ast", "other"}) {
      EPackage ePackage = EcoreFactory.eINSTANCE.createEPackage();
      ePackage.setName(name);
      EClass eClass = EcoreFactory.eINSTANCE.createEClass();
      eClass.setName(name.toUpperCase(Locale.ROOT));
      ePackage.getEClassifiers().add(eClass);
      resource.getContents().add(ePackage);
    }
    return resource;
  }

  private static byte[] singleBinaryFile(final InMemoryFileSystemAccess fsa) {
    assertEquals(1, fsa.getBinaryFiles().size(), STORED_FILES);
    return fsa.getBinaryFiles().values().iterator().next();
  }

  private static Map<String, byte[]> readEntries(final byte[] zip) throws IOException {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        entries.put(entry.getName(), in.readAllBytes());
      }
    }
    return entries;
  }

  @ParameterizedTest(name = "split contents: {0}")
  @ValueSource(booleans = {false, true})
  public void testPreparedSaveStoresResourceAsCaptured(final boolean splitContents) throws IOException {
    DirectLinkingResourceStorageFacade facade = new TestFacade();
    StorageAwareResource resource = createResource(facade, splitContents);
    InMemoryFileSystemAccess savedFsa = new InMemoryFileSystemAccess();
    facade.saveResource(resource, savedFsa);

    InMemoryFileSystemAccess preparedFsa = new InMemoryFileSystemAccess();
    Runnable save = facade.prepareSaveResource(resource, preparedFsa);
    assertNotNull(save, SAVE_PREPARED);
    assertTrue(preparedFsa.getAllFiles().isEmpty(), "nothing stored before the prepared save runs");
    // the prepared save must not read the resource any more
    resource.getContents().clear();
    save.run();

    assertEquals(preparedFsa.getBinaryFiles().keySet(), savedFsa.getBinaryFiles().keySet(), STORED_FILES);
    Map<String, byte[]> expected = readEntries(singleBinaryFile(savedFsa));
    Map<String, byte[]> actual = readEntries(singleBinaryFile(preparedFsa));
    assertEquals(expected.keySet().stream().toList(), actual.keySet().stream().toList(), "entries");
    for (Map.Entry<String, byte[]> entry : expected.entrySet()) {
      assertArrayEquals(entry.getValue(), actual.get(entry.getKey()), entry.getKey());
    }
  }

  @Test
  public void testPreparedSaveCapturesSourceAndNodeModel() throws IOException {
    DirectLinkingResourceStorageFacade facade = new DirectLinkingResourceStorageFacade();
    StorageAwareResource resource = ProxyModelAssociationsAdapterTest.createStorageAwareResource(facade, URI.createURI("memory:/parsed.mydsl"), false);
    new ResourceSetImpl().getResources().add(resource);
    byte[] source = "test linewrap space example;".getBytes(StandardCharsets.UTF_8);
    resource.load(new ByteArrayInputStream(source), Map.of());
    assertTrue(resource.getErrors().isEmpty(), resource.getErrors().toString());
    InMemoryFileSystemAccess fsa = new InMemoryFileSystemAccess();
    Runnable save = facade.prepareSaveResource(resource, fsa);
    assertNotNull(save, SAVE_PREPARED);
    resource.unload();
    save.run();
    Map<String, byte[]> entries = readEntries(singleBinaryFile(fsa));
    assertArrayEquals(source, entries.get("source"), "captured source");
    assertTrue(entries.get("node-model").length > 0, "captured node model");
  }

  @Test
  public void testPreparedSaveOfResourceWithErrorsDeletesStorage() {
    DirectLinkingResourceStorageFacade facade = new TestFacade();
    StorageAwareResource resource = createResource(facade, false);
    InMemoryFileSystemAccess fsa = new InMemoryFileSystemAccess();
    facade.saveResource(resource, fsa);
    singleBinaryFile(fsa);

    resource.getErrors().add(mock(Resource.Diagnostic.class));
    Runnable save = facade.prepareSaveResource(resource, fsa);
    assertNotNull(save, SAVE_PREPARED);
    assertEquals(1, fsa.getBinaryFiles().size(), "storage deleted by the prepared save only");
    save.run();
    assertTrue(fsa.getAllFiles().isEmpty(), STORAGE_DELETED);
  }

  @Test
  public void testFailingPreparedSaveDeletesStorage() {
    DirectLinkingResourceStorageFacade facade = new TestFacade();
    StorageAwareResource resource = createResource(facade, false);
    List<String> deleted = new ArrayList<>();
    InMemoryFileSystemAccess fsa = new InMemoryFileSystemAccess() {
      @Override
      public void generateFile(final String fileName, final String outputConfigName, final InputStream content) {
        throw new IllegalStateException("cannot write");
      }

      @Override
      public void deleteFile(final String fileName, final String outputConfigName) {
        deleted.add(fileName);
      }
    };
    Runnable save = facade.prepareSaveResource(resource, fsa);
    assertNotNull(save, SAVE_PREPARED);
    assertThrows(IllegalStateException.class, save::run);
    assertEquals(1, deleted.size(), STORAGE_DELETED);
  }

  @Test
  public void testCustomizedSaveIsNotPrepared() {
    DirectLinkingResourceStorageFacade facade = new TestFacade() {
      @Override
      public void saveResource(final StorageAwareResource resource, final IFileSystemAccessExtension3 fsa) {
        resource.getErrors();
        super.saveResource(resource, fsa);
      }
    };
    StorageAwareResource resource = createResource(facade, false);
    assertNull(facade.prepareSaveResource(resource, new InMemoryFileSystemAccess()), "customized save must be called instead");
  }

}