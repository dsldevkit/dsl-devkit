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
package com.avaloq.tools.ddk.check.scoping.internal;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.xtext.common.types.TypesPackage;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.scoping.IGlobalScopeProvider;
import org.eclipse.xtext.scoping.IScope;
import org.eclipse.xtext.util.IResourceScopeCache;
import org.eclipse.xtext.util.Tuples;
import org.eclipse.xtext.xbase.scoping.XImportSectionNamespaceScopeProvider;

import com.google.common.base.Predicate;
import com.google.common.collect.ImmutableList;
import com.google.inject.Inject;


/**
 * Import section scope provider whose global type scope asks for each name once per resource, as Xtend's type scope does.
 */
public class CachingImportSectionNamespaceScopeProvider extends XImportSectionNamespaceScopeProvider {

  @Inject
  private IResourceScopeCache resourceScopeCache;

  @Inject
  private IGlobalScopeProvider globalScopeProvider;

  @Override
  protected IScope getGlobalScope(final Resource context, final EReference reference, final Predicate<IEObjectDescription> filter) {
    if (filter != null || !TypesPackage.Literals.JVM_TYPE.isSuperTypeOf(reference.getEReferenceType())) {
      return super.getGlobalScope(context, reference, filter);
    }
    // cached below the wrapper, so that every lookup is recorded as an imported name
    return wrap(resourceScopeCache.get(Tuples.create(CachingImportSectionNamespaceScopeProvider.class, reference), context, () -> new CachingScope(globalScopeProvider.getScope(context, reference, null))));
  }

  /** Scope that remembers what its delegate answered for a name, including that it found nothing. */
  private static final class CachingScope implements IScope {

    private final IScope delegate;
    private final Map<QualifiedName, List<IEObjectDescription>> elementsByName = new ConcurrentHashMap<>();

    CachingScope(final IScope delegate) {
      this.delegate = delegate;
    }

    @Override
    public IEObjectDescription getSingleElement(final QualifiedName name) {
      List<IEObjectDescription> elements = elements(name);
      return elements.isEmpty() ? null : elements.get(0);
    }

    @Override
    public Iterable<IEObjectDescription> getElements(final QualifiedName name) {
      return elements(name);
    }

    private List<IEObjectDescription> elements(final QualifiedName name) {
      List<IEObjectDescription> elements = elementsByName.get(name);
      if (elements == null) {
        // not computeIfAbsent: the delegate may look up other names in this scope
        elements = ImmutableList.copyOf(delegate.getElements(name));
        elementsByName.put(name, elements);
      }
      return elements;
    }

    @Override
    public IEObjectDescription getSingleElement(final EObject object) {
      return delegate.getSingleElement(object);
    }

    @Override
    public Iterable<IEObjectDescription> getElements(final EObject object) {
      return delegate.getElements(object);
    }

    @Override
    public Iterable<IEObjectDescription> getAllElements() {
      return delegate.getAllElements();
    }

    @Override
    public String toString() {
      return "cached " + delegate; //$NON-NLS-1$
    }
  }

}
