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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.BinaryResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.resource.persistence.StorageAwareResource;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.modelinference.InferredModelAssociator;
import com.google.common.base.Ascii;


/**
 * Tests that {@link DirectLinkingResourceStorageWritable} writes the positional paths of model associations into containment lists below, at and above the
 * size from which their positions are indexed, into several such lists and into deeply nested objects with the same bytes as a linear search of every list,
 * and that the associations load again.
 */
@SuppressWarnings({"restriction", "nls", "unchecked"})
public class LargeContainmentListAssociationsStorageTest {

  private static final URI SOURCE_URI = URI.createURI("memory:/large.mydsl");
  private static final URI TARGET_URI = URI.createURI("target:/target.ecore");
  private static final int THRESHOLD = 512;
  private static final int NESTING_DEPTH = 40;
  private static final String ASSOCIATIONS = "associations";

  private static EPackage createPackage(final String name, final int classCount) {
    EPackage ePackage = EcoreFactory.eINSTANCE.createEPackage();
    ePackage.setName(name);
    for (int i = 0; i < classCount; i++) {
      EClass eClass = EcoreFactory.eINSTANCE.createEClass();
      eClass.setName(name + "C" + i);
      ePackage.getEClassifiers().add(eClass);
    }
    return ePackage;
  }

  private static EObject createExternalClass(final ResourceSet resourceSet) {
    Resource targetResource = new ResourceImpl(TARGET_URI);
    resourceSet.getResources().add(targetResource);
    EPackage external = createPackage("External", 1);
    targetResource.getContents().add(external);
    return external.getEClassifiers().get(0);
  }

  /**
   * Returns the objects to associate in the given list: those at both ends, in the middle and around the threshold.
   */
  private static List<EObject> selectObjects(final List<? extends EObject> list) {
    List<EObject> selected = new ArrayList<>();
    int size = list.size();
    for (int position : new int[] {0, 1, size / 2, THRESHOLD - 2, THRESHOLD - 1, THRESHOLD, size - 1}) {
      if (position < size && !selected.contains(list.get(position))) {
        selected.add(list.get(position));
      }
    }
    return selected;
  }

  /**
   * Associates the selected objects of the given lists, alternating between the lists, with a selected object of the next list and with an object of another
   * resource, which is a proxy for every second association.
   */
  private static void associate(final InferredModelAssociator.Adapter adapter, final List<List<? extends EObject>> lists, final EObject external) {
    EObject proxy = EcoreFactory.eINSTANCE.createEClass();
    ((InternalEObject) proxy).eSetProxyURI(EcoreUtil.getURI(external));
    List<List<EObject>> selections = new ArrayList<>();
    lists.forEach(list -> selections.add(selectObjects(list)));
    for (int p = 0; p < THRESHOLD; p++) {
      for (int l = 0; l < selections.size(); l++) {
        List<EObject> selection = selections.get(l);
        if (p < selection.size()) {
          List<EObject> nextSelection = selections.get((l + 1) % selections.size());
          EObject target = nextSelection.get(Math.min(p, nextSelection.size() - 1));
          Deque<EObject> targets = new ArrayDeque<>();
          targets.add(target);
          targets.add(p % 2 == 0 ? external : proxy);
          adapter.getSourceToInferredModelMap().put(selection.get(p), targets);
          adapter.getInferredModelToSourceMap().computeIfAbsent(target, k -> new ArrayDeque<>()).add(selection.get(p));
          adapter.getInferredModelToSourceMap().computeIfAbsent(external, k -> new ArrayDeque<>()).add(selection.get(p));
        }
      }
    }
  }

  private static void writeExpectedEObjectURI(final BinaryResourceImpl.EObjectOutputStream out, final EObject obj, final Resource context) throws IOException {
    if (obj.eResource() == context) {
      out.writeBoolean(true);
      List<Integer> path = new ArrayList<>();
      EObject child = obj;
      for (EObject container = child.eContainer(); container != null; container = child.eContainer()) {
        EStructuralFeature feature = child.eContainingFeature();
        if (feature.isMany()) {
          path.add(0, ((List<EObject>) container.eGet(feature, false)).indexOf(child));
        }
        path.add(0, container.eClass().getFeatureID(feature));
        child = container;
      }
      path.add(0, context.getContents().indexOf(child));
      out.writeCompressedInt(path.size());
      for (int segment : path) {
        out.writeCompressedInt(segment);
      }
    } else {
      out.writeBoolean(false);
      out.writeString(uri(obj).toString());
    }
  }

  private static void writeExpectedMap(final BinaryResourceImpl.EObjectOutputStream out, final Map<EObject, Deque<EObject>> map, final Resource context) throws IOException {
    out.writeCompressedInt(map.size());
    for (Entry<EObject, Deque<EObject>> entry : map.entrySet()) {
      writeExpectedEObjectURI(out, entry.getKey(), context);
      out.writeCompressedInt(entry.getValue().size());
      for (EObject target : entry.getValue()) {
        writeExpectedEObjectURI(out, target, context);
      }
    }
  }

  /**
   * Writes the associations like the writable did before positions were indexed, with a linear search of every containment list.
   */
  private static byte[] writeExpectedAssociations(final InferredModelAssociator.Adapter adapter, final Resource context) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    BinaryResourceImpl.EObjectOutputStream out = new BinaryResourceImpl.EObjectOutputStream(bytes, null);
    writeExpectedMap(out, adapter.getSourceToInferredModelMap(), context);
    out.writeByte(Ascii.GS);
    out.writeBoolean(true); // the external object has several sources
    writeExpectedMap(out, adapter.getInferredModelToSourceMap(), context);
    out.flush();
    return bytes.toByteArray();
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

  private static URI uri(final EObject obj) {
    return obj.eIsProxy() ? ((InternalEObject) obj).eProxyURI() : EcoreUtil.getURI(obj);
  }

  private static List<URI> uris(final Deque<EObject> objects) {
    List<URI> uris = new ArrayList<>();
    objects.forEach(obj -> uris.add(uri(obj)));
    return uris;
  }

  private static void assertSameAssociations(final Map<EObject, Deque<EObject>> expected, final Map<EObject, Deque<EObject>> actual) {
    assertEquals(expected.size(), actual.size(), "number of associations");
    Iterator<Entry<EObject, Deque<EObject>>> actualEntries = actual.entrySet().iterator();
    for (Entry<EObject, Deque<EObject>> expectedEntry : expected.entrySet()) {
      Entry<EObject, Deque<EObject>> actualEntry = actualEntries.next();
      assertEquals(uri(expectedEntry.getKey()), uri(actualEntry.getKey()), "association source");
      assertEquals(uris(expectedEntry.getValue()), uris(actualEntry.getValue()), "association targets of " + uri(expectedEntry.getKey()));
    }
  }

  @Test
  public void testPathsIntoLargeContainmentLists() throws IOException {
    ResourceSet resourceSet = new ResourceSetImpl();
    final EObject external = createExternalClass(resourceSet);
    DirectLinkingResourceStorageFacade facade = new DirectLinkingResourceStorageFacade() {
      @Override
      public boolean isStoreNodeModel() {
        return false;
      }
    };
    StorageAwareResource resource = ProxyModelAssociationsAdapterTest.createStorageAwareResource(facade, SOURCE_URI, false);
    resourceSet.getResources().add(resource);

    EPackage root = createPackage("root", 3);
    EPackage below = createPackage("below", THRESHOLD - 1);
    EPackage at = createPackage("at", THRESHOLD);
    EPackage above = createPackage("above", 2 * THRESHOLD + 76);
    root.getESubpackages().add(below);
    root.getESubpackages().add(at);
    root.getESubpackages().add(above);
    EClass withFeatures = (EClass) at.getEClassifiers().get(THRESHOLD - 1);
    for (int i = 0; i < THRESHOLD + 88; i++) {
      EStructuralFeature feature = EcoreFactory.eINSTANCE.createEAttribute();
      feature.setName("f" + i);
      withFeatures.getEStructuralFeatures().add(feature);
    }
    EPackage nesting = root;
    for (int i = 0; i < NESTING_DEPTH; i++) {
      EPackage nested = createPackage("n" + i, 1);
      nesting.getESubpackages().add(nested);
      nesting = nested;
    }
    EPackage deep = createPackage("deep", THRESHOLD + 8);
    nesting.getESubpackages().add(deep);
    resource.getContents().add(createPackage("first", 2));
    resource.getContents().add(root);

    InferredModelAssociator.Adapter adapter = new InferredModelAssociator.Adapter();
    associate(adapter, List.of(root.getEClassifiers(), below.getEClassifiers(), at.getEClassifiers(), above.getEClassifiers(), withFeatures.getEStructuralFeatures(), deep.getEClassifiers()), external);
    resource.eAdapters().add(adapter);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    facade.createResourceStorageWritable(out).writeResource(resource);
    byte[] zip = out.toByteArray();
    assertArrayEquals(writeExpectedAssociations(adapter, resource), readEntry(zip, ASSOCIATIONS), ASSOCIATIONS);

    ResourceSet readResourceSet = new ResourceSetImpl();
    createExternalClass(readResourceSet);
    StorageAwareResource loaded = ProxyModelAssociationsAdapterTest.createStorageAwareResource(facade, SOURCE_URI, false);
    readResourceSet.getResources().add(loaded);
    loaded.loadFromStorage(facade.createResourceStorageLoadable(new ByteArrayInputStream(zip)));
    InferredModelAssociator.Adapter loadedAdapter = (InferredModelAssociator.Adapter) EcoreUtil.getAdapter(loaded.eAdapters(), InferredModelAssociator.Adapter.class);
    assertNotNull(loadedAdapter, "loaded associations");
    assertSameAssociations(adapter.getSourceToInferredModelMap(), loadedAdapter.getSourceToInferredModelMap());
    assertSameAssociations(adapter.getInferredModelToSourceMap(), loadedAdapter.getInferredModelToSourceMap());
  }

}
