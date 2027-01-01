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
package com.avaloq.tools.ddk.xtext.builder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.xtext.builder.impl.BuildData;
import org.eclipse.xtext.builder.impl.SourceLevelURICache;
import org.eclipse.xtext.generator.AbstractFileSystemAccess2;
import org.eclipse.xtext.generator.IFileSystemAccessExtension3;
import org.eclipse.xtext.generator.InMemoryFileSystemAccess;
import org.eclipse.xtext.resource.persistence.IResourceStorageFacade;
import org.eclipse.xtext.resource.persistence.StorageAwareResource;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.tracing.ITraceSet;
import com.avaloq.tools.ddk.tracing.NullTraceSet;
import com.avaloq.tools.ddk.xtext.build.IBinaryModelStore;
import com.avaloq.tools.ddk.xtext.formatter.FormatterTestLanguageRuntimeModule;
import com.avaloq.tools.ddk.xtext.layered.IXtextTargetPlatform;
import com.avaloq.tools.ddk.xtext.layered.IXtextTargetPlatformManager;
import com.avaloq.tools.ddk.xtext.resource.persistence.DirectLinkingResourceStorageFacade;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.util.Modules;


/**
 * Tests that {@link MonitoredClusteringBuilderState#storeBinaryResource(Resource, org.eclipse.xtext.builder.impl.BuildData)} only lets the binary storage
 * workers store data captured by the builder, without accessing the resource, and only treats a resource as stored once its binary is written.
 */
@SuppressWarnings({"restriction", "nls"})
public class BinaryResourceStorageTest {

  private static final URI SOURCE_URI = URI.createURI("memory:/source.mydsl");
  private static final String ACCESSED_BY_WORKER = "resource accessed by a binary storage worker";
  private static final String LOADED_FROM_BINARY = "loaded from its binary once written";
  private static final String STORED_BINARIES = "stored binaries";

  /** Builder state giving access to the binary storage. */
  private static final class TestBuilderState extends MonitoredClusteringBuilderState {
    TestBuilderState(final IFileSystemAccessExtension3 fileSystemAccess) throws ReflectiveOperationException {
      super(mock(IXtextTargetPlatformManager.class));
      Field field = MonitoredClusteringBuilderState.class.getDeclaredField("fileSystemAccess");
      field.setAccessible(true); // NOPMD AvoidAccessibilityAlteration - field injection without the builder's bindings
      field.set(this, fileSystemAccess);
      IXtextTargetPlatform platform = mock(IXtextTargetPlatform.class);
      when(platform.getBinaryModelStore()).thenReturn(mock(IBinaryModelStore.class));
      updateBinaryStorageAvailability(platform);
    }

    void store(final Resource resource, final BuildData buildData) {
      storeBinaryResource(resource, buildData);
    }

    void awaitStored() {
      awaitBinaryStorageExecutorTermination();
    }
  }

  /** Resource recording whether any other thread than its owner accesses it. */
  public static class OwnedResource extends StorageAwareResource {
    private final Thread owner = Thread.currentThread();
    private volatile boolean accessedByOtherThread; // NOPMD AvoidUsingVolatile

    private void checkOwner() {
      if (Thread.currentThread() != owner) {
        accessedByOtherThread = true;
      }
    }

    @Override
    public synchronized EList<EObject> getContents() {
      checkOwner();
      return super.getContents();
    }

    @Override
    public EList<Diagnostic> getErrors() {
      checkOwner();
      return super.getErrors();
    }

    @Override
    public URI getURI() {
      checkOwner();
      return super.getURI();
    }

    boolean isAccessedByOtherThread() {
      return accessedByOtherThread;
    }
  }

  /** File system access whose writes wait until released. */
  private static final class BlockingFileSystemAccess extends InMemoryFileSystemAccess {
    private final CountDownLatch release = new CountDownLatch(1);
    private final List<Integer> availableSizes = new CopyOnWriteArrayList<>();

    @Override
    public void generateFile(final String fileName, final String outputConfigName, final InputStream content) {
      try {
        assertTrue(release.await(1, TimeUnit.MINUTES), "released");
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
      availableSizes.add(content instanceof ByteArrayInputStream ? ((ByteArrayInputStream) content).available() : -1);
      super.generateFile(fileName, outputConfigName, content);
    }
  }

  private static DirectLinkingResourceStorageFacade createFacade() {
    return new DirectLinkingResourceStorageFacade() {
      @Override
      public boolean isStoreNodeModel() {
        return false;
      }
    };
  }

  private static <T extends StorageAwareResource> T createResource(final IResourceStorageFacade facade, final Class<T> type) {
    Injector injector = Guice.createInjector(Modules.override(new FormatterTestLanguageRuntimeModule()).with(binder -> {
      binder.bind(AbstractFileSystemAccess2.class).to(InMemoryFileSystemAccess.class);
      binder.bind(ITraceSet.class).to(NullTraceSet.class);
      binder.bind(IResourceStorageFacade.class).toInstance(facade);
    }));
    T resource = injector.getInstance(type);
    resource.setURI(SOURCE_URI);
    new ResourceSetImpl().getResources().add(resource);
    EPackage ePackage = EcoreFactory.eINSTANCE.createEPackage();
    ePackage.setName("stored");
    resource.getContents().add(ePackage);
    return resource;
  }

  private static BuildData createBuildData(final Set<URI> sources) {
    SourceLevelURICache cache = new SourceLevelURICache();
    cache.getSources().addAll(sources);
    BuildData buildData = mock(BuildData.class);
    when(buildData.getSourceLevelURICache()).thenReturn(cache);
    return buildData;
  }

  @Test
  public void testWorkersStoreCapturedBinaryWithoutAccessingResource() throws Exception {
    DirectLinkingResourceStorageFacade facade = createFacade();
    InMemoryFileSystemAccess expected = new InMemoryFileSystemAccess();
    facade.saveResource(createResource(facade, StorageAwareResource.class), expected);

    BlockingFileSystemAccess fsa = new BlockingFileSystemAccess();
    TestBuilderState state = new TestBuilderState(fsa);
    OwnedResource resource = createResource(facade, OwnedResource.class);
    BuildData buildData = createBuildData(Set.of(SOURCE_URI));

    state.store(resource, buildData);
    // the builder owns the resource again as soon as the binary is captured
    resource.getContents().clear();
    resource.getResourceSet().getResources().clear();
    assertTrue(buildData.getSourceLevelURICache().getSources().contains(SOURCE_URI), "loaded from source while its binary is not written");
    fsa.release.countDown();
    state.awaitStored();

    assertFalse(resource.isAccessedByOtherThread(), ACCESSED_BY_WORKER);
    assertFalse(buildData.getSourceLevelURICache().getSources().contains(SOURCE_URI), LOADED_FROM_BINARY);
    assertEquals(1, fsa.getBinaryFiles().size(), STORED_BINARIES);
    byte[] stored = fsa.getBinaryFiles().values().iterator().next();
    assertEquals(List.of(stored.length), fsa.availableSizes, "size available to the file system access");
    assertArrayEquals(entry(expected.getBinaryFiles().values().iterator().next()), entry(stored), "stored contents");
  }

  @Test
  public void testWorkersDeleteBinaryOfResourceWithErrors() throws Exception {
    DirectLinkingResourceStorageFacade facade = createFacade();
    InMemoryFileSystemAccess fsa = new InMemoryFileSystemAccess();
    facade.saveResource(createResource(facade, StorageAwareResource.class), fsa);
    assertEquals(1, fsa.getBinaryFiles().size(), STORED_BINARIES);

    TestBuilderState state = new TestBuilderState(fsa);
    OwnedResource resource = createResource(facade, OwnedResource.class);
    resource.getErrors().add(mock(Resource.Diagnostic.class));
    BuildData buildData = createBuildData(Set.of(SOURCE_URI));
    state.store(resource, buildData);
    state.awaitStored();

    assertFalse(resource.isAccessedByOtherThread(), ACCESSED_BY_WORKER);
    assertTrue(fsa.getAllFiles().isEmpty(), "binary deleted");
  }

  @Test
  public void testCustomizedFacadeSavesSynchronously() throws Exception {
    List<Thread> savingThreads = new CopyOnWriteArrayList<>();
    DirectLinkingResourceStorageFacade facade = new DirectLinkingResourceStorageFacade() {
      @Override
      public boolean isStoreNodeModel() {
        return false;
      }

      @Override
      public void saveResource(final StorageAwareResource resource, final IFileSystemAccessExtension3 fsa) {
        savingThreads.add(Thread.currentThread());
        super.saveResource(resource, fsa);
      }
    };
    InMemoryFileSystemAccess fsa = new InMemoryFileSystemAccess();
    TestBuilderState state = new TestBuilderState(fsa);
    BuildData buildData = createBuildData(Set.of(SOURCE_URI));
    state.store(createResource(facade, OwnedResource.class), buildData);

    assertEquals(List.of(Thread.currentThread()), savingThreads, "saved by the builder");
    assertEquals(1, fsa.getBinaryFiles().size(), STORED_BINARIES);
    assertFalse(buildData.getSourceLevelURICache().getSources().contains(SOURCE_URI), LOADED_FROM_BINARY);
    state.awaitStored();
    assertNotEquals(0, fsa.getBinaryFiles().values().iterator().next().length, "binary size");
  }

  private static byte[] entry(final byte[] zip) throws IOException {
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      ZipEntry entry = in.getNextEntry();
      assertEquals("emf-contents", entry.getName(), "first entry");
      return in.readAllBytes();
    }
  }

}