/*******************************************************************************
 * Copyright (c) 2016 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Group AG - initial API and implementation
 *******************************************************************************/

package com.avaloq.tools.ddk.xtext.resource.persistence;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.BinaryResourceImpl.EObjectOutputStream;
import org.eclipse.emf.ecore.util.EcoreEList;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.xtext.linking.lazy.LazyURIEncoder;


/**
 * {@link EObjectOutputStream} subclass which provides {@link #writeEObjectURI(EObject, Resource)} to serialize an EObject's URI using a compact representation.
 */
class DirectLinkingEObjectOutputStream extends EObjectOutputStream {

  private static final Logger LOG = LogManager.getLogger(DirectLinkingEObjectOutputStream.class);

  static final boolean LOCAL_EOBJECT = true;

  /** Minimum number of siblings for which the positions in a containment list are indexed instead of searched linearly. */
  static final int SIBLING_INDEX_THRESHOLD = 512;

  private static final int INITIAL_PATH_CAPACITY = 16;

  /** Reversed fragment path of the object being written, reused for all objects written to this stream. */
  private int[] path = new int[INITIAL_PATH_CAPACITY];

  /** Positions of the elements of large containment lists, by list identity; created on first use. */
  private Map<InternalEList<?>, Map<EObject, Integer>> siblingIndexes;

  DirectLinkingEObjectOutputStream(final OutputStream outputStream, final Map<?, ?> options) throws IOException {
    super(outputStream, options);
  }

  /**
   * Writes a binary representation of the given object's URI to this output stream. For objects contained by the given resource the object's
   * {@link Resource#getURIFragment(EObject) URI fragment} will be used. For objects in other resources the
   * {@link org.eclipse.emf.ecore.util.EcoreUtil#getURI(EObject) full URI} will be written.
   *
   * @param obj
   *          object to write, must not be {@code null}
   * @param context
   *          resource being serialized, must not be {@code null}
   * @throws IOException
   *           if an I/O exception occurred
   */
  void writeEObjectURI(final EObject obj, final Resource context) throws IOException {
    Resource resource = obj.eResource();
    if (resource == context) { // NOPMD
      writeBoolean(LOCAL_EOBJECT);
      writeEObjectURIFragmentPath(obj);
    } else {
      String uriString = null;
      if (obj.eIsProxy()) {
        URI proxyURI = ((InternalEObject) obj).eProxyURI();
        uriString = proxyURI.fragment().startsWith(LazyURIEncoder.XTEXT_LINK) ? null : proxyURI.toString();
      } else if (resource != null) {
        uriString = resource.getURI().toString() + '#' + resource.getURIFragment(obj);
      } else {
        LOG.warn("Encountered dangling object while serializing " + context.getURI() + ": " + obj); //$NON-NLS-1$ //$NON-NLS-2$
      }
      writeBoolean(!LOCAL_EOBJECT);
      writeString(uriString);
    }
  }

  /**
   * Computes a short positional URI fragment path. These are more efficient than fragments returned by {@link org.eclipse.xtext.resource.IFragmentProvider}, as
   * the latter may contain name-based segments, which require a lookup to resolve.
   *
   * @param obj
   *          object to get URI fragment for, must not be {@code null}
   * @throws IOException
   *           if an I/O exception occurred
   */
  @SuppressWarnings("unchecked")
  private void writeEObjectURIFragmentPath(final EObject obj) throws IOException {
    int size = 0;
    InternalEObject internalEObject = (InternalEObject) obj;
    for (InternalEObject container = internalEObject.eInternalContainer(); container != null; container = internalEObject.eInternalContainer()) {
      EStructuralFeature feature = internalEObject.eContainingFeature();
      if (feature.isMany()) {
        size = addToPath(size, indexOf((EList<EObject>) container.eGet(feature, false), internalEObject));
      }
      size = addToPath(size, container.eClass().getFeatureID(feature));
      internalEObject = container;
    }

    size = addToPath(size, internalEObject.eResource().getContents().indexOf(internalEObject));
    writeCompressedInt(size);
    for (int i = size - 1; i >= 0; i--) {
      writeCompressedInt(path[i]);
    }
  }

  /**
   * Appends a segment to the reversed fragment path, growing the path if needed.
   *
   * @param size
   *          number of segments in the path
   * @param segment
   *          segment to append
   * @return new number of segments in the path
   */
  private int addToPath(final int size, final int segment) {
    if (size == path.length) {
      path = Arrays.copyOf(path, size * 2);
    }
    path[size] = segment;
    return size + 1;
  }

  /**
   * Returns the position of the given object in the given containment list. The positions in a list with at least {@link #SIBLING_INDEX_THRESHOLD} elements are
   * indexed once per stream instead of being searched linearly for every object written. Only {@link EcoreEList}s are indexed, as these are held by their
   * owner, whereas other lists, such as feature map views, may be created anew on every access.
   *
   * @param siblings
   *          containment list holding the object, must not be {@code null}
   * @param obj
   *          object to get the position of, must not be {@code null}
   * @return position of the object in the list
   */
  private int indexOf(final List<EObject> siblings, final EObject obj) {
    if (siblings instanceof EcoreEList && siblings.size() >= SIBLING_INDEX_THRESHOLD) {
      InternalEList<?> indexedSiblings = (InternalEList<?>) siblings;
      if (siblingIndexes == null) {
        siblingIndexes = new IdentityHashMap<>();
      }
      Integer index = siblingIndexes.computeIfAbsent(indexedSiblings, DirectLinkingEObjectOutputStream::createSiblingIndex).get(obj);
      // the list may have changed since it was indexed
      if (index != null && index < indexedSiblings.size() && indexedSiblings.basicGet(index) == obj) {
        return index;
      }
    }
    return siblings.indexOf(obj);
  }

  /**
   * Indexes the positions of the elements of the given list without resolving proxies.
   *
   * @param siblings
   *          list to index, must not be {@code null}
   * @return positions of the elements of the list, never {@code null}
   */
  private static Map<EObject, Integer> createSiblingIndex(final InternalEList<?> siblings) {
    int size = siblings.size();
    Map<EObject, Integer> index = new IdentityHashMap<>(size);
    // backwards, so that the first position wins like in List#indexOf should an object occur more than once
    for (int i = size - 1; i >= 0; i--) {
      index.put((EObject) siblings.basicGet(i), i);
    }
    return index;
  }

}
