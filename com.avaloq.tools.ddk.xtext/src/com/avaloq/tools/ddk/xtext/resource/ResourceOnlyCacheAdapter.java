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
package com.avaloq.tools.ddk.xtext.resource;

import java.util.Collection;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.util.OnChangeEvictingCache;
import org.eclipse.xtext.util.OnChangeEvictingCache.CacheAdapter;

import com.avaloq.tools.ddk.xtext.build.BuildPhases;


/**
 * A {@link CacheAdapter} which adapts only its resource and none of the objects in it.
 * <p>
 * Its values are cleared explicitly (e.g. after installing or discarding the derived state) and on changes of the resource itself (root contents, load
 * state, URI), but not on changes of the objects in the resource. Avoids attaching an adapter to every object, and calling {@link Resource#getContents()},
 * which may load the resource or install its derived state.
 * </p>
 * <p>
 * {@link OnChangeEvictingCache} uses the cache adapter already on a resource, so it must be installed before any cache is used for the resource.
 * </p>
 */
public class ResourceOnlyCacheAdapter extends CacheAdapter {

  /**
   * System property which disables the resource-only cache adapter in the second build phase if set to {@code false}; see {@link PhaseTwoInstaller}.
   * The default is {@code true}. It is read whenever it is used.
   */
  public static final String PHASE_TWO_PROPERTY = "com.avaloq.tools.ddk.xtext.phaseTwoResourceOnlyCacheAdapter"; //$NON-NLS-1$

  /**
   * Installs a {@link ResourceOnlyCacheAdapter} on the given resource unless it already has a {@link CacheAdapter}.
   *
   * @param resource
   *          the resource, must not be {@code null}
   * @return the cache adapter of the resource, never {@code null}
   */
  public static CacheAdapter install(final Resource resource) {
    CacheAdapter adapter = (CacheAdapter) EcoreUtil.getAdapter(resource.eAdapters(), CacheAdapter.class);
    if (adapter == null) {
      ResourceOnlyCacheAdapter newAdapter = new ResourceOnlyCacheAdapter();
      resource.eAdapters().add(newAdapter);
      newAdapter.setResource(resource);
      adapter = newAdapter;
    }
    return adapter;
  }

  /**
   * Returns whether the resource-only cache adapter is used in the second build phase.
   *
   * @return {@code false} if {@value #PHASE_TWO_PROPERTY} is set to {@code false} (ignoring case), {@code true} otherwise
   */
  public static boolean isPhaseTwoEnabled() {
    return !Boolean.FALSE.toString().equalsIgnoreCase(System.getProperty(PHASE_TWO_PROPERTY));
  }

  /**
   * Installs a {@link ResourceOnlyCacheAdapter} on each resource added to a resource set by the given notification, unless it already has a
   * {@link CacheAdapter}.
   *
   * @param notification
   *          a notification of a change of the resources of a resource set, must not be {@code null}
   */
  private static void installOnAddedResources(final Notification notification) {
    if (notification.getEventType() == Notification.ADD) {
      install((Resource) notification.getNewValue());
    } else if (notification.getEventType() == Notification.ADD_MANY) {
      for (Object resource : (Collection<?>) notification.getNewValue()) {
        install((Resource) resource);
      }
    }
  }

  @Override
  protected void setTarget(final Resource target) {
    basicSetTarget(target);
  }

  @Override
  protected void unsetTarget(final Resource target) {
    basicUnsetTarget(target);
  }

  @Override
  protected void selfAdapt(final Notification notification) {
    // the objects of the resource are not adapted
  }

  /**
   * Adapter for a {@link ResourceSet} which installs a {@link ResourceOnlyCacheAdapter} on every resource added while the resource set is
   * {@link BuildPhases#isIndexing(Notifier) indexing}.
   */
  public static final class IndexingInstaller extends AdapterImpl {

    private IndexingInstaller() {
      // use addTo
    }

    /**
     * Adds an {@link IndexingInstaller} to the given resource set unless it already has one.
     *
     * @param resourceSet
     *          the resource set, must not be {@code null}
     */
    public static void addTo(final ResourceSet resourceSet) {
      if (EcoreUtil.getExistingAdapter(resourceSet, IndexingInstaller.class) == null) {
        resourceSet.eAdapters().add(new IndexingInstaller());
      }
    }

    @Override
    public boolean isAdapterForType(final Object type) {
      return type == IndexingInstaller.class;
    }

    @Override
    public void notifyChanged(final Notification notification) {
      if (notification.getFeatureID(ResourceSet.class) != ResourceSet.RESOURCE_SET__RESOURCES
          || !BuildPhases.isIndexing((Notifier) notification.getNotifier())) {
        return;
      }
      installOnAddedResources(notification);
    }
  }

  /**
   * Adapter for a {@link ResourceSet} which installs a {@link ResourceOnlyCacheAdapter} on every resource added while the resource set is not
   * {@link BuildPhases#isIndexing(Notifier) indexing}, i.e. in the second (linking, validation and generation) build phase.
   * <p>
   * A builder adds it to its resource set before the second build phase and removes it afterwards; it is meant for build resource sets only, whose
   * objects change only through explicit cache clears (installing or discarding the derived state), inside
   * {@link OnChangeEvictingCache#execWithoutCacheClear(Resource, org.eclipse.xtext.util.concurrent.IUnitOfWork) execWithoutCacheClear} (linking) or
   * through memoizing getters, which must store a value that does not invalidate the values the cache already holds.
   * The {@code ParallelResourceLoader} of {@code com.avaloq.tools.ddk.xtext.builder} adds it to the resource sets of its loader
   * threads if the resource set of the build has it. Does nothing if {@value ResourceOnlyCacheAdapter#PHASE_TWO_PROPERTY} is {@code false}.
   * </p>
   */
  public static final class PhaseTwoInstaller extends AdapterImpl {

    private PhaseTwoInstaller() {
      // use addTo
    }

    /**
     * Adds a {@link PhaseTwoInstaller} to the given resource set unless it already has one or {@value ResourceOnlyCacheAdapter#PHASE_TWO_PROPERTY} is
     * {@code false}.
     * <p>
     * Must be called before resources are added to the resource set, since a resource keeps the first cache adapter installed on it.
     * </p>
     *
     * @param resourceSet
     *          the resource set, must not be {@code null}
     */
    public static void addTo(final ResourceSet resourceSet) {
      if (isPhaseTwoEnabled() && !isInstalled(resourceSet)) {
        resourceSet.eAdapters().add(new PhaseTwoInstaller());
      }
    }

    /**
     * Removes the {@link PhaseTwoInstaller} from the given resource set, if it has one. The resources in the resource set keep their cache adapter.
     *
     * @param resourceSet
     *          the resource set, must not be {@code null}
     */
    public static void removeFrom(final ResourceSet resourceSet) {
      resourceSet.eAdapters().removeIf(PhaseTwoInstaller.class::isInstance);
    }

    /**
     * Returns whether the given resource set has a {@link PhaseTwoInstaller}.
     *
     * @param resourceSet
     *          the resource set, must not be {@code null}
     * @return whether the resource set has a {@link PhaseTwoInstaller}
     */
    public static boolean isInstalled(final ResourceSet resourceSet) {
      return EcoreUtil.getExistingAdapter(resourceSet, PhaseTwoInstaller.class) != null;
    }

    @Override
    public boolean isAdapterForType(final Object type) {
      return type == PhaseTwoInstaller.class;
    }

    @Override
    public void notifyChanged(final Notification notification) {
      if (notification.getFeatureID(ResourceSet.class) != ResourceSet.RESOURCE_SET__RESOURCES
          || BuildPhases.isIndexing((Notifier) notification.getNotifier()) || !isPhaseTwoEnabled()) {
        return;
      }
      installOnAddedResources(notification);
    }
  }

}
