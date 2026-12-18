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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.BinaryResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.xtext.generator.AbstractFileSystemAccess2;
import org.eclipse.xtext.generator.InMemoryFileSystemAccess;
import org.eclipse.xtext.resource.persistence.IResourceStorageFacade;
import org.eclipse.xtext.resource.persistence.StorageAwareResource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.avaloq.tools.ddk.tracing.ITraceSet;
import com.avaloq.tools.ddk.tracing.NullTraceSet;
import com.avaloq.tools.ddk.xtext.formatter.FormatterTestLanguageRuntimeModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.name.Names;
import com.google.inject.util.Modules;


/**
 * Tests that {@link DirectLinkingResourceStorageWritable} writes the same bytes for the same model whether references to another resource are resolved or
 * still proxies when the resource is stored.
 */
@SuppressWarnings({"restriction", "nls", "unchecked"})
public class CanonicalExternalReferencesStorageTest {

  private static final URI SOURCE_URI = URI.createURI("memory:/source.mydsl");
  private static final URI TARGET_URI = URI.createURI("target:/target.ecore");
  private static final String TARGET_NAME = "Target";
  private static final String TARGET_FRAGMENT = "//" + TARGET_NAME;

  private static DirectLinkingResourceStorageFacade createFacade() {
    return new DirectLinkingResourceStorageFacade() {
      @Override
      public boolean isStoreNodeModel() {
        return false;
      }
    };
  }

  private static StorageAwareResource createStorageAwareResource(final DirectLinkingResourceStorageFacade facade, final boolean splitContents) {
    Injector injector = Guice.createInjector(Modules.override(new FormatterTestLanguageRuntimeModule()).with(binder -> {
      binder.bind(AbstractFileSystemAccess2.class).to(InMemoryFileSystemAccess.class);
      binder.bind(ITraceSet.class).to(NullTraceSet.class);
      binder.bind(Boolean.class).annotatedWith(Names.named(DirectLinkingResourceStorageFacade.SPLIT_CONTENTS)).toInstance(splitContents);
      binder.bind(IResourceStorageFacade.class).toInstance(facade);
    }));
    StorageAwareResource resource = injector.getInstance(StorageAwareResource.class);
    resource.setURI(SOURCE_URI);
    return resource;
  }

  /**
   * Stores a resource with three classes all extending the class {@code Target} of another resource; the first {@code resolvedCount} references hold the
   * target itself (resolved), the others each hold their own proxy, as unresolved references do.
   *
   * @param resolvedCount
   *          the number of resolved references
   * @param splitContents
   *          whether the contents are split into {@code emf-ast} and {@code emf-other-contents}
   * @return the stored bytes of the entry with the classes
   */
  private static byte[] store(final int resolvedCount, final boolean splitContents) throws IOException {
    ResourceSet resourceSet = new ResourceSetImpl();
    Resource targetResource = new ResourceImpl(TARGET_URI);
    resourceSet.getResources().add(targetResource);
    EPackage targetPackage = EcoreFactory.eINSTANCE.createEPackage();
    targetPackage.setName("target");
    EClass target = EcoreFactory.eINSTANCE.createEClass();
    target.setName(TARGET_NAME);
    targetPackage.getEClassifiers().add(target);
    targetResource.getContents().add(targetPackage);

    DirectLinkingResourceStorageFacade facade = createFacade();
    StorageAwareResource resource = createStorageAwareResource(facade, splitContents);
    resourceSet.getResources().add(resource);
    EPackage ast = EcoreFactory.eINSTANCE.createEPackage();
    ast.setName("ast");
    EPackage other = EcoreFactory.eINSTANCE.createEPackage();
    other.setName("other");
    for (int i = 0; i < 3; i++) {
      EClass eClass = EcoreFactory.eINSTANCE.createEClass();
      eClass.setName("C" + i);
      if (i < resolvedCount) {
        eClass.getESuperTypes().add(target);
      } else {
        EClass proxy = EcoreFactory.eINSTANCE.createEClass();
        ((InternalEObject) proxy).eSetProxyURI(TARGET_URI.appendFragment(TARGET_FRAGMENT));
        eClass.getESuperTypes().add(proxy);
      }
      other.getEClassifiers().add(eClass);
    }
    resource.getContents().add(ast);
    resource.getContents().add(other);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    facade.createResourceStorageWritable(out).writeResource(resource);
    return readEntry(out.toByteArray(), splitContents ? "emf-other-contents" : "emf-contents");
  }

  private static byte[] readEntry(final byte[] zip, final String name) throws IOException {
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        if (name.equals(entry.getName())) {
          return in.readAllBytes();
        }
      }
    }
    throw new AssertionError("no zip entry " + name);
  }

  @ParameterizedTest(name = "split contents: {0}")
  @ValueSource(booleans = {false, true})
  public void testSameBytesWhetherResolvedOrProxy(final boolean splitContents) throws IOException {
    byte[] allResolved = store(3, splitContents);
    assertArrayEquals(allResolved, store(1, splitContents), "one resolved, two proxies");
    assertArrayEquals(allResolved, store(0, splitContents), "all proxies");
  }

  @ParameterizedTest(name = "split contents: {0}")
  @ValueSource(booleans = {false, true})
  public void testStoredReferencesLoadAsProxiesToOneTarget(final boolean splitContents) throws IOException {
    byte[] bytes = store(1, splitContents);
    Resource loaded = new ResourceImpl(SOURCE_URI);
    new ResourceSetImpl().getResources().add(loaded);
    BinaryResourceImpl.EObjectInputStream in = new BinaryResourceImpl.EObjectInputStream(new ByteArrayInputStream(bytes), Collections.emptyMap());
    in.loadResource(loaded);

    EPackage other = (EPackage) loaded.getContents().get(splitContents ? 0 : 1);
    assertEquals(3, other.getEClassifiers().size(), "classes");
    URI firstProxyUri = null;
    for (Object classifier : other.getEClassifiers()) {
      EClass superType = ((InternalEList<EClass>) ((EClass) classifier).getESuperTypes()).basicGet(0);
      assertNotNull(superType, "super type");
      assertTrue(superType.eIsProxy(), "super type is a proxy");
      URI proxyUri = ((InternalEObject) superType).eProxyURI();
      // external references are stored as portable URIs (resolved by the DDK storage loadable), so only check that all three agree and name the target
      assertTrue(proxyUri.toString().endsWith(TARGET_NAME), "proxy URI names the target: " + proxyUri);
      if (firstProxyUri == null) {
        firstProxyUri = proxyUri;
      } else {
        assertEquals(firstProxyUri, proxyUri, "same proxy URI for all references");
      }
    }
  }

}
