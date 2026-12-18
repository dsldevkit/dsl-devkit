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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.common.util.WrappedException;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.impl.MinimalEObjectImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.generator.AbstractFileSystemAccess2;
import org.eclipse.xtext.generator.InMemoryFileSystemAccess;
import org.eclipse.xtext.resource.persistence.IResourceStorageFacade;
import org.eclipse.xtext.resource.persistence.ResourceStorageLoadable;
import org.eclipse.xtext.resource.persistence.StorageAwareResource;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.tracing.ITraceSet;
import com.avaloq.tools.ddk.tracing.NullTraceSet;
import com.avaloq.tools.ddk.xtext.formatter.FormatterTestLanguageRuntimeModule;
import com.avaloq.tools.ddk.xtext.modelinference.InferredModelAssociator;
import com.avaloq.tools.ddk.xtext.resource.ResourceSetOptions;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.name.Names;
import com.google.inject.util.Modules;


/**
 * Tests that {@code ProxyModelAssociationsAdapter} clears {@link ResourceSetOptions#skipModel(ResourceSet)} while loading
 * associations and restores the previous flag value afterwards.
 */
@SuppressWarnings({"restriction", "nls"})
public class ProxyModelAssociationsAdapterTest {

  private static final URI SOURCE_URI = URI.createURI("memory:/source.mydsl");
  private static final URI SECOND_SOURCE_URI = URI.createURI("memory:/second.mydsl");
  private static final URI TARGET_URI = URI.createURI("target:/target.xmi");

  private Boolean skipModelObservedDuringLoad;

  private static final class InMemoryStorageFacade extends DirectLinkingResourceStorageFacade {
    private byte[] bytes;
    private boolean failOnReload;
    private boolean failLookupOnReload;
    private int loadCount;

    @Override
    public boolean isStoreNodeModel() {
      return false;
    }

    void setBytes(final byte[] bytes) {
      this.bytes = bytes.clone();
    }

    void setFailOnReload(final boolean failOnReload) {
      this.failOnReload = failOnReload;
    }

    void setFailLookupOnReload(final boolean failLookupOnReload) {
      this.failLookupOnReload = failLookupOnReload;
    }

    @Override
    public ResourceStorageLoadable getOrCreateResourceStorageLoadable(final StorageAwareResource resource) {
      loadCount++;
      if (failLookupOnReload && loadCount > 1) {
        throw new IllegalStateException("Simulated failure opening the storage");
      }
      if (failOnReload && loadCount > 1) {
        return createResourceStorageLoadable(new InputStream() {
          @Override
          public int read() throws IOException {
            throw new IOException("Simulated failure reading associations");
          }
        });
      }
      return createResourceStorageLoadable(new ByteArrayInputStream(bytes));
    }
  }

  static StorageAwareResource createStorageAwareResource(final DirectLinkingResourceStorageFacade facade, final URI uri, final boolean splitContents) {
    Injector injector = Guice.createInjector(Modules.override(new FormatterTestLanguageRuntimeModule()).with(binder -> {
      binder.bind(AbstractFileSystemAccess2.class).to(InMemoryFileSystemAccess.class);
      binder.bind(ITraceSet.class).to(NullTraceSet.class);
      binder.bind(Boolean.class).annotatedWith(Names.named(DirectLinkingResourceStorageFacade.SPLIT_CONTENTS)).toInstance(splitContents);
      binder.bind(IResourceStorageFacade.class).toInstance(facade);
    }));
    StorageAwareResource resource = injector.getInstance(StorageAwareResource.class);
    resource.setURI(uri);
    return resource;
  }

  private static byte[] serializeResourceWithAssociation(final InMemoryStorageFacade facade, final EObject externalTarget) throws IOException {
    ResourceSet writeResourceSet = new ResourceSetImpl();
    StorageAwareResource resource = createStorageAwareResource(facade, SOURCE_URI, false);
    writeResourceSet.getResources().add(resource);

    EObject sourceElement = EcoreFactory.eINSTANCE.createEObject();
    resource.getContents().add(sourceElement);

    InferredModelAssociator.Adapter adapter = new InferredModelAssociator.Adapter();
    Deque<EObject> targets = new ArrayDeque<>(1);
    targets.add(externalTarget);
    adapter.getSourceToInferredModelMap().put(sourceElement, targets);
    resource.eAdapters().add(adapter);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    facade.createResourceStorageWritable(out).writeResource(resource);
    return out.toByteArray();
  }

  private static byte[] serializeSplitContentsResource(final InMemoryStorageFacade facade, final URI uri, final String packageName) throws IOException {
    ResourceSet writeResourceSet = new ResourceSetImpl();
    StorageAwareResource resource = createStorageAwareResource(facade, uri, true);
    writeResourceSet.getResources().add(resource);

    EPackage astRoot = EcoreFactory.eINSTANCE.createEPackage();
    astRoot.setName(packageName);
    EClass sourceClass = EcoreFactory.eINSTANCE.createEClass();
    sourceClass.setName(packageName + "Class");
    astRoot.getEClassifiers().add(sourceClass);
    EObject inferredElement = EcoreFactory.eINSTANCE.createEObject();
    resource.getContents().add(astRoot);
    resource.getContents().add(inferredElement);

    InferredModelAssociator.Adapter adapter = new InferredModelAssociator.Adapter();
    Deque<EObject> targets = new ArrayDeque<>(1);
    targets.add(inferredElement);
    adapter.getSourceToInferredModelMap().put(sourceClass, targets);
    resource.eAdapters().add(adapter);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    facade.createResourceStorageWritable(out).writeResource(resource);
    return out.toByteArray();
  }

  private static StorageAwareResource loadWithProxiedAssociations(final InMemoryStorageFacade facade, final ResourceSet readResourceSet, final URI uri, final boolean splitContents) throws IOException {
    readResourceSet.getLoadOptions().put(ResourceLoadMode.class, ResourceLoadMode.PROXIED_NODE_MODEL_AND_ASSOCIATIONS);
    StorageAwareResource loadedResource = createStorageAwareResource(facade, uri, splitContents);
    readResourceSet.getResources().add(loadedResource);
    loadedResource.loadFromStorage(facade.getOrCreateResourceStorageLoadable(loadedResource));
    return loadedResource;
  }

  private void registerExternalTargetFactory(final ResourceSet readResourceSet, final EObject externalTarget) {
    readResourceSet.getResourceFactoryRegistry().getProtocolToFactoryMap().put(TARGET_URI.scheme(), (Resource.Factory) uri -> new ResourceImpl(uri) {
      @Override
      public void load(final Map<?, ?> options) {
        if (!isLoaded) {
          skipModelObservedDuringLoad = ResourceSetOptions.skipModel(readResourceSet);
          getContents().add(externalTarget);
          isLoaded = true;
        }
      }
    });
  }

  @Test
  public void clearsSkipModelDuringLoadAndRestoresTrueAfterwards() throws IOException {
    EObject writeTarget = EcoreFactory.eINSTANCE.createEObject();
    Resource writeTargetResource = new ResourceImpl(TARGET_URI);
    writeTargetResource.getContents().add(writeTarget);

    InMemoryStorageFacade facade = new InMemoryStorageFacade();
    facade.setBytes(serializeResourceWithAssociation(facade, writeTarget));

    ResourceSet readResourceSet = new ResourceSetImpl();
    EObject readTarget = EcoreFactory.eINSTANCE.createEObject();
    registerExternalTargetFactory(readResourceSet, readTarget);

    StorageAwareResource loadedResource = loadWithProxiedAssociations(facade, readResourceSet, SOURCE_URI, false);
    ResourceSetOptions.setSkipModel(readResourceSet, true);

    InferredModelAssociator.Adapter proxyAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(loadedResource.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(proxyAdapter);

    Map<EObject, Deque<EObject>> map = proxyAdapter.getSourceToInferredModelMap();

    assertEquals(Boolean.FALSE, skipModelObservedDuringLoad, "skipModel must be false while resolving associated model elements");
    assertTrue(ResourceSetOptions.skipModel(readResourceSet), "skipModel must be restored to true after associations finish loading");
    assertEquals(1, map.size());
    assertSame(readTarget, map.values().iterator().next().getFirst());
  }

  @Test
  public void keepsSkipModelFalseWhenOriginallyFalse() throws IOException {
    EObject writeTarget = EcoreFactory.eINSTANCE.createEObject();
    Resource writeTargetResource = new ResourceImpl(TARGET_URI);
    writeTargetResource.getContents().add(writeTarget);

    InMemoryStorageFacade facade = new InMemoryStorageFacade();
    facade.setBytes(serializeResourceWithAssociation(facade, writeTarget));

    ResourceSet readResourceSet = new ResourceSetImpl();
    EObject readTarget = EcoreFactory.eINSTANCE.createEObject();
    registerExternalTargetFactory(readResourceSet, readTarget);

    StorageAwareResource loadedResource = loadWithProxiedAssociations(facade, readResourceSet, SOURCE_URI, false);
    assertFalse(ResourceSetOptions.skipModel(readResourceSet));

    InferredModelAssociator.Adapter proxyAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(loadedResource.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(proxyAdapter);

    Map<EObject, Deque<EObject>> inverseMap = proxyAdapter.getInferredModelToSourceMap();

    assertFalse(ResourceSetOptions.skipModel(readResourceSet), "skipModel must remain false when it was false before loading associations");
    assertEquals(1, inverseMap.size());
  }

  @Test
  public void restoresSkipModelWhenLoadingAssociationsFails() throws IOException {
    EObject writeTarget = EcoreFactory.eINSTANCE.createEObject();
    Resource writeTargetResource = new ResourceImpl(TARGET_URI);
    writeTargetResource.getContents().add(writeTarget);

    InMemoryStorageFacade facade = new InMemoryStorageFacade();
    facade.setBytes(serializeResourceWithAssociation(facade, writeTarget));
    facade.setFailOnReload(true);

    ResourceSet readResourceSet = new ResourceSetImpl();
    StorageAwareResource loadedResource = loadWithProxiedAssociations(facade, readResourceSet, SOURCE_URI, false);
    ResourceSetOptions.setSkipModel(readResourceSet, true);

    InferredModelAssociator.Adapter proxyAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(loadedResource.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(proxyAdapter);

    assertThrows(WrappedException.class, proxyAdapter::getSourceToInferredModelMap);
    assertTrue(ResourceSetOptions.skipModel(readResourceSet), "skipModel must be restored even when association loading throws an IOException");
  }

  @Test
  public void subsequentSplitContentsResourceSkipsAstAfterAssociationLoad() throws IOException {
    InMemoryStorageFacade firstFacade = new InMemoryStorageFacade();
    firstFacade.setBytes(serializeSplitContentsResource(firstFacade, SOURCE_URI, "first"));
    InMemoryStorageFacade secondFacade = new InMemoryStorageFacade();
    secondFacade.setBytes(serializeSplitContentsResource(secondFacade, SECOND_SOURCE_URI, "second"));

    ResourceSet readResourceSet = new ResourceSetImpl();
    StorageAwareResource firstResource = loadWithProxiedAssociations(firstFacade, readResourceSet, SOURCE_URI, true);
    ResourceSetOptions.setSkipModel(readResourceSet, true);

    InferredModelAssociator.Adapter firstAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(firstResource.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(firstAdapter);
    Map<EObject, Deque<EObject>> associations = firstAdapter.getSourceToInferredModelMap();
    assertEquals(1, associations.size());
    assertTrue(ResourceSetOptions.skipModel(readResourceSet), "skipModel must remain true after resolving first resource's associations");

    StorageAwareResource secondResource = loadWithProxiedAssociations(secondFacade, readResourceSet, SECOND_SOURCE_URI, true);
    assertEquals(2, secondResource.getContents().size());
    assertSame(MinimalEObjectImpl.Container.class, secondResource.getContents().get(0).getClass(), "subsequent split-contents resource must skip its AST when skipModel is restored to true");
  }

  @Test
  public void repeatsTheLoadAfterAFailedLoad() throws IOException {
    EObject writeTarget = EcoreFactory.eINSTANCE.createEObject();
    Resource writeTargetResource = new ResourceImpl(TARGET_URI);
    writeTargetResource.getContents().add(writeTarget);

    InMemoryStorageFacade facade = new InMemoryStorageFacade();
    facade.setBytes(serializeResourceWithAssociation(facade, writeTarget));
    facade.setFailOnReload(true);

    ResourceSet readResourceSet = new ResourceSetImpl();
    registerExternalTargetFactory(readResourceSet, EcoreFactory.eINSTANCE.createEObject());
    StorageAwareResource loadedResource = loadWithProxiedAssociations(facade, readResourceSet, SOURCE_URI, false);

    InferredModelAssociator.Adapter proxyAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(loadedResource.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(proxyAdapter);

    assertThrows(WrappedException.class, proxyAdapter::getSourceToInferredModelMap);
    assertThrows(WrappedException.class, proxyAdapter::getSourceToInferredModelMap, "the next access must report the load failure again");

    facade.setFailOnReload(false);
    assertEquals(1, proxyAdapter.getSourceToInferredModelMap().size(), "the associations must load when the storage can be read again");
  }

  @Test
  public void repeatsTheLoadAfterAFailedStorageLookup() throws IOException {
    EObject writeTarget = EcoreFactory.eINSTANCE.createEObject();
    Resource writeTargetResource = new ResourceImpl(TARGET_URI);
    writeTargetResource.getContents().add(writeTarget);

    InMemoryStorageFacade facade = new InMemoryStorageFacade();
    facade.setBytes(serializeResourceWithAssociation(facade, writeTarget));
    facade.setFailLookupOnReload(true);

    ResourceSet readResourceSet = new ResourceSetImpl();
    registerExternalTargetFactory(readResourceSet, EcoreFactory.eINSTANCE.createEObject());
    StorageAwareResource loadedResource = loadWithProxiedAssociations(facade, readResourceSet, SOURCE_URI, false);

    InferredModelAssociator.Adapter proxyAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(loadedResource.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(proxyAdapter);

    assertThrows(IllegalStateException.class, proxyAdapter::getSourceToInferredModelMap);
    assertThrows(IllegalStateException.class, proxyAdapter::getSourceToInferredModelMap, "the next access must report the failure again");

    facade.setFailLookupOnReload(false);
    assertEquals(1, proxyAdapter.getSourceToInferredModelMap().size(), "the associations must load when the storage can be opened again");
  }

}
