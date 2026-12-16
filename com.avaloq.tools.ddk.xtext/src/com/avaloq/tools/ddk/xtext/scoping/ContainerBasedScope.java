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
package com.avaloq.tools.ddk.xtext.scoping;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.EObjectDescription;
import org.eclipse.xtext.resource.IContainer;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.scoping.IScope;

import com.avaloq.tools.ddk.caching.CacheManager;
import com.avaloq.tools.ddk.xtext.naming.QualifiedNamePattern;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;


/**
 * A scope whose contents are given by a ContainerQuery on some container.
 */
public class ContainerBasedScope extends AbstractRecursiveScope {

  /** Marks an alias lookup whose result only an enumeration of the container determines. */
  private static final IEObjectDescription ENUMERATE = EObjectDescription.create("<enumerate>", null); //$NON-NLS-1$

  /** The container. */
  private final IContainer container;

  /** The query. */
  private final ContainerQuery criteria;

  private final Collection<INameFunction> nameFunctions;

  private Map<QualifiedName, IEObjectDescription> contentByNameCache;

  private Map<QualifiedName, IEObjectDescription> aliasByNameCache;

  /**
   * Create a new scope with id, parent, container, query, and case-sensitivity.
   *
   * @param id
   *          The id of the scope.
   * @param parent
   *          The parent scope.
   * @param container
   *          The container to run the query in.
   * @param query
   *          The query.
   * @param nameFunctions
   *          The name functions to apply
   * @param caseInsensitive
   *          The scope's case-sensitivity.
   */
  public ContainerBasedScope(final String id, final IScope parent, final IContainer container, final ContainerQuery query, final Iterable<INameFunction> nameFunctions, final boolean caseInsensitive) {
    super(id, parent, caseInsensitive);
    this.container = container;
    this.criteria = query;
    this.nameFunctions = nameFunctions instanceof Collection ? (Collection<INameFunction>) nameFunctions : ImmutableList.copyOf(nameFunctions);
  }

  // Using QualifiedName#toLowerCase() not String#toLowerCase()
  @SuppressWarnings({"PMD.UseLocaleWithCaseConversions", "PMD.NPathComplexity"})
  @Override
  public synchronized IEObjectDescription getSingleElement(final QualifiedName name) {
    if (nameFunctions != null && nameFunctions.contains(NameFunctions.exportNameFunction())) {
      final boolean ignoreCase = isIgnoreCase();
      final QualifiedName lookupName = ignoreCase ? name.toLowerCase() : name;
      if (contentByNameCache == null) {
        contentByNameCache = CacheManager.getInstance().createLocalMapCache("ContainerBasedScope#contentByNameCache"); //$NON-NLS-1$
      }
      final IEObjectDescription cachedResult = contentByNameCache.get(lookupName);
      if (cachedResult != null) {
        if (cachedResult != NULL_DESCRIPTION) {
          return cachedResult;
        }
        // Otherwise check for aliasing and if yes revert to normal behavior or delegate or parent otherwise
      } else {
        if (matchesNamePattern(lookupName)) {
          final ContainerQuery copy = ((ContainerQuery.Builder) criteria).copy().name(lookupName).ignoreCase(ignoreCase);
          final Iterable<IEObjectDescription> queryResult = copy.execute(container);
          IEObjectDescription description = Iterables.getFirst(queryResult, null);
          if (description != null) {
            contentByNameCache.put(lookupName, description);
            return description;
          }
          contentByNameCache.put(lookupName, NULL_DESCRIPTION);
        }
      }
      // in case of aliasing revert to normal behavior
      return nameFunctions.size() > 1 ? getSingleAliasedElement(name, lookupName) : getParent().getSingleElement(name);
    } else {
      return super.getSingleElement(name);
    }
  }

  /**
   * Returns the element whose name is an alias, i.e. a name given by a name function other than the export name function. If all those
   * functions know the {@link INameFunction#candidateExportNames(QualifiedName) candidate export names}, the candidates are looked up instead
   * of enumerating the container. A single local element with the name is returned; if there are several, the container is enumerated, as the
   * order of a lookup by name may differ from that of an enumeration.
   *
   * @param name
   *          the name, must not be {@code null}
   * @param lookupName
   *          the name in lower case if this scope is case insensitive, must not be {@code null}
   * @return the element, from the parent scope if this scope has none, or {@code null} if neither has one
   */
  private IEObjectDescription getSingleAliasedElement(final QualifiedName name, final QualifiedName lookupName) {
    if (aliasByNameCache == null) {
      aliasByNameCache = CacheManager.getInstance().createLocalMapCache("ContainerBasedScope#aliasByNameCache"); //$NON-NLS-1$
    }
    IEObjectDescription result = aliasByNameCache.get(lookupName);
    if (result == null) {
      result = findAliasedLocalElement(lookupName);
      aliasByNameCache.put(lookupName, result);
    }
    if (result == ENUMERATE) { // NOPMD CompareObjectsWithEquals
      return super.getSingleElement(name);
    }
    return result == NULL_DESCRIPTION ? getParent().getSingleElement(name) : result; // NOPMD CompareObjectsWithEquals
  }

  /**
   * Finds the local element whose name is an alias by looking up the candidate export names.
   *
   * @param lookupName
   *          the name in lower case if this scope is case insensitive, must not be {@code null}
   * @return the element, {@link #NULL_DESCRIPTION} if there is none, or {@link #ENUMERATE} if the container must be enumerated, never
   *         {@code null}
   */
  // Using QualifiedName#toLowerCase() not String#toLowerCase()
  @SuppressWarnings("PMD.UseLocaleWithCaseConversions")
  private IEObjectDescription findAliasedLocalElement(final QualifiedName lookupName) {
    final Collection<QualifiedName> candidateExportNames = getCandidateExportNames(lookupName);
    if (candidateExportNames == null) {
      return ENUMERATE;
    }
    final boolean ignoreCase = isIgnoreCase();
    final Set<QualifiedName> candidates = new LinkedHashSet<>();
    for (final QualifiedName candidate : candidateExportNames) {
      final QualifiedName candidateLookupName = ignoreCase ? candidate.toLowerCase() : candidate;
      if (!candidateLookupName.equals(lookupName) && matchesNamePattern(candidateLookupName)) {
        candidates.add(candidateLookupName);
      }
    }
    IEObjectDescription result = NULL_DESCRIPTION;
    for (final QualifiedName candidate : candidates) {
      final ContainerQuery copy = ((ContainerQuery.Builder) criteria).copy().name(candidate).ignoreCase(ignoreCase);
      for (final IEObjectDescription element : toLocalElements(copy.execute(container))) {
        final QualifiedName elementName = element.getName();
        if (lookupName.equals(ignoreCase ? elementName.toLowerCase() : elementName)) {
          if (result != NULL_DESCRIPTION) { // NOPMD CompareObjectsWithEquals
            return ENUMERATE;
          }
          result = element;
        }
      }
    }
    return result;
  }

  /**
   * Returns the export names to look up for an element whose name is an alias: the union of the
   * {@link INameFunction#candidateExportNames(QualifiedName) candidate export names} of the name functions other than the export name
   * function.
   *
   * @param lookupName
   *          the name, in lower case if this scope is case insensitive, must not be {@code null}
   * @return the candidate export names, or {@code null} if a name function does not know them, in which case the container is enumerated
   */
  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull") // unknown candidates differ from no candidates
  protected Collection<QualifiedName> getCandidateExportNames(final QualifiedName lookupName) {
    final Set<QualifiedName> result = new LinkedHashSet<>();
    for (final INameFunction function : nameFunctions) {
      if (!NameFunctions.exportNameFunction().equals(function)) {
        final Collection<QualifiedName> candidates = function.candidateExportNames(lookupName);
        if (candidates == null) {
          return null;
        }
        result.addAll(candidates);
      }
    }
    return result;
  }

  /**
   * Whether a name is matched by the name pattern of the query of this scope.
   *
   * @param lookupName
   *          the name in lower case if this scope is case insensitive, must not be {@code null}
   * @return whether the name may be the name of an element of the query
   */
  // Using QualifiedName#toLowerCase() not String#toLowerCase()
  @SuppressWarnings("PMD.UseLocaleWithCaseConversions")
  private boolean matchesNamePattern(final QualifiedName lookupName) {
    QualifiedName namePattern = criteria.getNamePattern();
    if (namePattern != null && isIgnoreCase()) {
      namePattern = namePattern.toLowerCase();
    }
    return namePattern == null || namePattern.equals(lookupName)
        || (namePattern instanceof QualifiedNamePattern && ((QualifiedNamePattern) namePattern).matches(lookupName));
  }

  // Using QualifiedName#toLowerCase() not String#toLowerCase()
  @SuppressWarnings("PMD.UseLocaleWithCaseConversions")
  @Override
  protected Iterable<IEObjectDescription> getLocalElementsByName(final QualifiedName name) {
    if (nameFunctions != null && nameFunctions.size() == 1 && nameFunctions.contains(NameFunctions.exportNameFunction())) {
      final boolean ignoreCase = isIgnoreCase();
      final QualifiedName lookupName = ignoreCase ? name.toLowerCase() : name;
      if (matchesNamePattern(lookupName)) {
        final ContainerQuery copy = ((ContainerQuery.Builder) criteria).copy().name(lookupName).ignoreCase(ignoreCase);
        return copy.execute(container);
      }
      return Collections.<IEObjectDescription> emptyList();
    } else {
      return super.getLocalElementsByName(name);
    }
  }

  @Override
  protected Iterable<IEObjectDescription> getAllLocalElements() {
    return toLocalElements(criteria.execute(container));
  }

  /**
   * Names descriptions of the container of this scope as its local elements, by applying the name functions of this scope.
   *
   * @param descriptions
   *          descriptions returned by the query of this scope or a copy of it, must not be {@code null}
   * @return the local elements, never {@code null}
   */
  private Iterable<IEObjectDescription> toLocalElements(final Iterable<IEObjectDescription> descriptions) {
    if (nameFunctions != null && !Iterables.isEmpty(nameFunctions)) {
      return EObjectDescriptions.map(descriptions, nameFunctions);
    }
    return descriptions;
  }

  @SuppressWarnings("nls")
  @Override
  public String toString() {
    String result = String.format("%s@%s (id: %s, query: %s, container: %s)", getClass().getName(), Integer.toHexString(hashCode()), getId(), criteria, container);
    final IScope parent = getParent();
    if (parent != IScope.NULLSCOPE) {
      result += "\n  >> " + parent.toString().replaceAll("\\\n", "\n  ");
    }
    return result;
  }
}
