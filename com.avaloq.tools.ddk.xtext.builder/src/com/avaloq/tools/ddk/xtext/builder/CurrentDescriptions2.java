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
package com.avaloq.tools.ddk.xtext.builder;

import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.notify.Adapter;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.xtext.EcoreUtil2;
import org.eclipse.xtext.builder.clustering.CurrentDescriptions;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IReferenceDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.IResourceDescriptions;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsData;

import com.avaloq.tools.ddk.xtext.resource.extensions.DelegatingResourceDescriptionsData;
import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptions2;
import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptionsData;
import com.avaloq.tools.ddk.xtext.resource.extensions.NullResourceDescriptionsData;
import com.avaloq.tools.ddk.xtext.resource.extensions.ResourceDescriptions2;


/**
 * Version of {@link CurrentDescriptions} supporting the new {@link IResourceDescriptions2} interface.
 */
public class CurrentDescriptions2 extends CurrentDescriptions implements IResourceDescriptions2 {

  private final IResourceDescriptionsData data;

  /**
   * Recognizes both build indexes while the outer class still bridges to Xtext's builder.
   *
   * @param adapter
   *          candidate resource set adapter
   * @return whether the adapter advertises a builder index key
   */
  private static boolean isBuildIndex(final Adapter adapter) {
    return adapter.isAdapterForType(CurrentDescriptions2.class) || adapter.isAdapterForType(CurrentDescriptions.class);
  }

  /**
   * Create a new index based on an old one.
   *
   * @param resourceSet
   *          The resource set
   * @param newData
   *          The new resource descriptions data
   */
  public CurrentDescriptions2(final ResourceSet resourceSet, final ResourceDescriptionsData newData) {
    super(resourceSet, newData);
    if (newData instanceof IResourceDescriptionsData) {
      data = (IResourceDescriptionsData) newData;
    } else if (newData != null) {
      data = new DelegatingResourceDescriptionsData(newData);
    } else {
      data = new NullResourceDescriptionsData();
    }
  }

  @Override
  public boolean isAdapterForType(final Object type) {
    return CurrentDescriptions2.class.equals(type) || super.isAdapterForType(type);
  }

  @Override
  public Set<URI> getAllURIs() {
    return data.getAllURIs();
  }

  @Override
  public Iterable<IResourceDescription> findAllReferencingResources(final Set<IResourceDescription> targetResources, final ReferenceMatchPolicy matchPolicy) {
    return data.findAllReferencingResources(targetResources, matchPolicy);
  }

  @Override
  public Iterable<IResourceDescription> findExactReferencingResources(final Set<IEObjectDescription> targetObjects, final ReferenceMatchPolicy matchPolicy) {
    return data.findExactReferencingResources(targetObjects, matchPolicy);
  }

  @Override
  public Iterable<IReferenceDescription> findReferencesToObjects(final Set<URI> targetObjects) {
    return data.findReferencesToObjects(targetObjects);
  }

  /**
   * Context-aware instance of our index.
   * FIXME: This is needed only because our ContainerManager needs access to the delegate as it uses it for its cache key. If we could do away with this, we
   * could remove this whole class and also its Guice binding in all languages. This class is used *only* when linking; it doesn't need to support the new
   * IResourceDEscriptions2 interface with the findReferences operations.
   */
  public static class ResourceSetAware implements IResourceDescriptions.IContextAware, IResourceDescriptions.IResourceSetAware, IResourceDescriptions2 {

    /** Base index, empty if the resource set has none. */
    private IResourceDescriptions2 delegate;

    /** Whether the resource set has an index. */
    private boolean indexFound;

    private ResourceSet resourceSet;

    /**
     * Set the context.
     *
     * @param ctx
     *          The context
     */
    @Override
    public void setContext(final Notifier ctx) {
      resourceSet = EcoreUtil2.getResourceSet(ctx);
      final IResourceDescriptions adapter = findIndex(resourceSet);
      indexFound = adapter != null;
      if (adapter instanceof IResourceDescriptions2) {
        delegate = (IResourceDescriptions2) adapter;
      } else if (adapter != null) {
        delegate = new ResourceDescriptions2(adapter);
      } else {
        delegate = new NullResourceDescriptionsData();
      }
    }

    /**
     * Finds the index of the build in progress among the adapters of the given resource set.
     *
     * @param context
     *          the resource set of the build, must not be {@code null}
     * @return the first index in the order of the adapters, or {@code null} if the resource set has none
     */
    private static IResourceDescriptions findIndex(final ResourceSet context) {
      final List<Adapter> adapters = context.eAdapters();
      for (int i = 0; i < adapters.size(); i++) {
        final Adapter adapter = adapters.get(i);
        if (adapter instanceof IResourceDescriptions && isBuildIndex(adapter)) {
          return (IResourceDescriptions) adapter;
        }
      }
      return null;
    }

    /**
     * Returns the index of the build in progress.
     *
     * @return the index, never {@code null}
     * @throws IllegalStateException
     *           if the resource set of the context has no index
     */
    private IResourceDescriptions2 getIndex() {
      if (!indexFound) {
        throw new IllegalStateException("The resource set has no index of a build in progress."); //$NON-NLS-1$
      }
      return delegate;
    }

    public IResourceDescriptions getDelegate() {
      return delegate;
    }

    @Override
    public ResourceSet getResourceSet() {
      return resourceSet;
    }

    @Override
    public Iterable<IResourceDescription> getAllResourceDescriptions() {
      return getIndex().getAllResourceDescriptions();
    }

    @Override
    public IResourceDescription getResourceDescription(final URI uri) {
      return getIndex().getResourceDescription(uri);
    }

    @Override
    public boolean isEmpty() {
      return getIndex().isEmpty();
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjects() {
      return getIndex().getExportedObjects();
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjects(final EClass type, final QualifiedName name, final boolean ignoreCase) {
      return getIndex().getExportedObjects(type, name, ignoreCase);
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjectsByType(final EClass type) {
      return getIndex().getExportedObjectsByType(type);
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjectsByObject(final EObject object) {
      return getIndex().getExportedObjectsByObject(object);
    }

    @Override
    public Set<URI> getAllURIs() {
      return delegate.getAllURIs();
    }

    @Override
    public Iterable<IResourceDescription> findAllReferencingResources(final Set<IResourceDescription> targetResources, final ReferenceMatchPolicy matchPolicy) {
      return delegate.findAllReferencingResources(targetResources, matchPolicy);
    }

    @Override
    public Iterable<IResourceDescription> findExactReferencingResources(final Set<IEObjectDescription> targetObjects, final ReferenceMatchPolicy matchPolicy) {
      return delegate.findExactReferencingResources(targetObjects, matchPolicy);
    }

    @Override
    public Iterable<IReferenceDescription> findReferencesToObjects(final Set<URI> targetObjects) {
      return delegate.findReferencesToObjects(targetObjects);
    }

  }

}
