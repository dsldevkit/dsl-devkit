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

import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IReferenceDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.impl.AbstractResourceDescription;

import com.avaloq.tools.ddk.xtext.resource.DetachableEObjectDescription.DetachedEObjectDescription;
import com.avaloq.tools.ddk.xtext.resource.ReferenceDescription;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Maps;


/**
 * Default {@link IDescriptionCopier}, whose copies do not reference the described resource or its objects.
 */
public class DetachedDescriptionCopier implements IDescriptionCopier {

  @Override
  public IResourceDescription copy(final IResourceDescription desc) {
    if (desc instanceof CopiedResourceDescription) {
      return desc;
    }
    final URI uri = desc.getURI();
    final ImmutableList.Builder<IEObjectDescription> exportedObjects = ImmutableList.builder();
    for (final IEObjectDescription object : desc.getExportedObjects()) {
      final URI objectUri = object.getEObjectURI();
      exportedObjects.add(copy(object, objectUri.trimFragment().equals(uri) ? objectUri : uri.appendFragment(objectUri.fragment())));
    }
    final ImmutableList.Builder<IReferenceDescription> referenceDescriptions = ImmutableList.builder();
    for (final IReferenceDescription reference : desc.getReferenceDescriptions()) {
      referenceDescriptions.add(copy(reference));
    }
    return new CopiedResourceDescription(uri, exportedObjects.build(), referenceDescriptions.build(), ImmutableList.copyOf(desc.getImportedNames()));
  }

  @Override
  public IEObjectDescription copy(final IEObjectDescription desc) {
    return copy(desc, desc.getEObjectURI());
  }

  @Override
  public IReferenceDescription copy(final IReferenceDescription desc) {
    if (desc instanceof ReferenceDescription) {
      return desc;
    }
    return new ReferenceDescription(desc.getSourceEObjectUri(), desc.getTargetEObjectUri(), desc.getEReference(), desc.getContainerEObjectURI(), desc.getIndexInList());
  }

  /**
   * Copies an object description.
   *
   * @param desc
   *          the object description, must not be {@code null}
   * @param uri
   *          the URI of the object in the copy
   * @return the copy, never {@code null}
   */
  private static IEObjectDescription copy(final IEObjectDescription desc, final URI uri) {
    return new DetachedEObjectDescription(desc.getName(), uri, desc.getEClass(), copyUserData(desc));
  }

  /**
   * Copies the user data of an object description, in the order of its keys.
   *
   * @param desc
   *          the object description, must not be {@code null}
   * @return the user data, never {@code null}
   */
  private static Map<String, String> copyUserData(final IEObjectDescription desc) {
    final String[] keys = desc.getUserDataKeys();
    final Map<String, String> userData = Maps.newLinkedHashMapWithExpectedSize(keys.length);
    for (final String key : keys) {
      userData.put(key, desc.getUserData(key));
    }
    // An immutable map is smaller but cannot hold null.
    return userData.containsKey(null) || userData.containsValue(null) ? userData : ImmutableMap.copyOf(userData);
  }

  /**
   * The copy of a resource description.
   */
  private static final class CopiedResourceDescription extends AbstractResourceDescription {

    private final URI uri;
    private final List<IEObjectDescription> exportedObjects;
    private final List<IReferenceDescription> referenceDescriptions;
    private final List<QualifiedName> importedNames;

    CopiedResourceDescription(final URI uri, final List<IEObjectDescription> exportedObjects, final List<IReferenceDescription> referenceDescriptions, final List<QualifiedName> importedNames) {
      this.uri = uri;
      this.exportedObjects = exportedObjects;
      this.referenceDescriptions = referenceDescriptions;
      this.importedNames = importedNames;
    }

    @Override
    public URI getURI() {
      return uri;
    }

    @Override
    protected List<IEObjectDescription> computeExportedObjects() {
      return exportedObjects;
    }

    @Override
    public Iterable<IReferenceDescription> getReferenceDescriptions() {
      return referenceDescriptions;
    }

    @Override
    public Iterable<QualifiedName> getImportedNames() {
      return importedNames;
    }

    @Override
    public String toString() {
      return getClass().getSimpleName() + '(' + uri + ')';
    }
  }

}
