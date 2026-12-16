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
package com.avaloq.tools.ddk.xtext.scoping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.EObjectDescription;
import org.eclipse.xtext.resource.IContainer;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.scoping.IScope;
import org.eclipse.xtext.scoping.impl.SimpleScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.avaloq.tools.ddk.xtext.naming.QualifiedNamePattern;


/**
 * Tests the lookup of aliases by {@link ContainerBasedScope#getSingleElement(QualifiedName)} with name functions that know their
 * {@link INameFunction#candidateExportNames(QualifiedName) candidate export names}.
 */
@SuppressWarnings({"nls", "PMD.JUnitTestContainsTooManyAsserts"})
public class ContainerBasedScopeTest {

  private static final String PREFIX = "obj_";

  private static final String CUSTOMER = "customer";

  private static final String CUSTOMER_UPPER_CASE = "CUSTOMER";

  private static final String OBJ_CUSTOMER = PREFIX + CUSTOMER;

  private static final String UNKNOWN = "unknown";

  private static final String ADDRESS = "address";

  /** Names objects by their export name without the prefix of its last segment, without knowing the candidate export names. */
  private static final INameFunction ALIAS = new AbstractNameFunction("Alias") {
    @Override
    public QualifiedName apply(final EObject from) {
      return null;
    }

    @Override
    public QualifiedName apply(final IEObjectDescription from) {
      final QualifiedName name = from.getName();
      final String lastSegment = name.getLastSegment();
      return lastSegment.startsWith(PREFIX) ? name.skipLast(1).append(lastSegment.substring(PREFIX.length())) : name;
    }
  };

  /** Names objects like {@link #ALIAS}, knowing the candidate export names of names with a single segment. */
  private static final INameFunction ALIAS_WITH_CANDIDATES = new AbstractNameFunction("AliasWithCandidates") {
    @Override
    public QualifiedName apply(final EObject from) {
      return null;
    }

    @Override
    public QualifiedName apply(final IEObjectDescription from) {
      return ALIAS.apply(from);
    }

    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull") // unknown candidates differ from no candidates
    @Override
    public Collection<QualifiedName> candidateExportNames(final QualifiedName name) {
      return name.getSegmentCount() == 1 ? List.of(QualifiedName.create(PREFIX + name.getFirstSegment())) : null;
    }
  };

  /**
   * A container of classes that records the index lookups made in it.
   */
  private static final class RecordingContainer implements IContainer {

    private final List<IEObjectDescription> descriptions;

    private final List<String> namedLookups = new ArrayList<>();

    private int typeLookups;

    RecordingContainer(final IEObjectDescription... descriptions) {
      this.descriptions = List.of(descriptions);
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjects(final EClass type, final QualifiedName name, final boolean ignoreCase) {
      namedLookups.add(name.toString());
      if (name instanceof QualifiedNamePattern pattern) {
        return descriptions.stream().filter(d -> pattern.matches(ignoreCase ? d.getName().toLowerCase() : d.getName())).toList();
      }
      return descriptions.stream().filter(d -> ignoreCase ? lowerCase(d.getName()).equals(lowerCase(name)) : d.getName().equals(name)).toList();
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjectsByType(final EClass type) {
      typeLookups++;
      return descriptions;
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjectsByObject(final EObject object) {
      return descriptions.stream().filter(d -> d.getEObjectOrProxy() == object).toList();
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjects() {
      return descriptions;
    }

    @Override
    public boolean isEmpty() {
      return descriptions.isEmpty();
    }

    @Override
    public Iterable<IResourceDescription> getResourceDescriptions() {
      return List.of();
    }

    @Override
    public int getResourceDescriptionCount() {
      return 0;
    }

    @Override
    public boolean hasResourceDescription(final URI uri) {
      return false;
    }

    @Override
    public IResourceDescription getResourceDescription(final URI uri) {
      return null;
    }

    private static String lowerCase(final QualifiedName name) {
      return name.toString().toLowerCase(Locale.ENGLISH);
    }
  }

  private static IEObjectDescription export(final String... segments) {
    return EObjectDescription.create(QualifiedName.create(segments), EcoreFactory.eINSTANCE.createEClass());
  }

  private static ContainerQuery.Builder newQuery() {
    return new ContainerQuery.Builder(new IDomain.NullMapper(), EcorePackage.Literals.ECLASS);
  }

  private static IScope scope(final IScope parent, final RecordingContainer container, final INameFunction alias) {
    return new ContainerBasedScope("test", parent, container, newQuery(), List.of(NameFunctions.exportNameFunction(), alias), true);
  }

  private static IEObjectDescription lookUp(final RecordingContainer container, final ContainerQuery.Builder query, final boolean caseInsensitive, final String name, final INameFunction... aliases) {
    final List<INameFunction> nameFunctions = new ArrayList<>();
    nameFunctions.add(NameFunctions.exportNameFunction());
    nameFunctions.addAll(List.of(aliases));
    return new ContainerBasedScope("test", IScope.NULLSCOPE, container, query, nameFunctions, caseInsensitive).getSingleElement(name(name));
  }

  private static QualifiedName name(final String... segments) {
    return QualifiedName.create(segments);
  }

  // Asserts that a lookup found the given object under the given name.
  private static void assertFound(final IEObjectDescription expected, final QualifiedName expectedName, final IEObjectDescription actual) {
    assertSame(expected.getEObjectOrProxy(), actual.getEObjectOrProxy(), "object");
    assertEquals(expectedName, actual.getName(), "name");
  }

  // Asserts that scopes on containers with the given exports find the same element for a name with and without candidate export names.
  private static void assertSameAsEnumeration(final QualifiedName name, final IEObjectDescription... exports) {
    final IEObjectDescription expected = scope(IScope.NULLSCOPE, new RecordingContainer(exports), ALIAS).getSingleElement(name);
    final IEObjectDescription actual = scope(IScope.NULLSCOPE, new RecordingContainer(exports), ALIAS_WITH_CANDIDATES).getSingleElement(name);
    if (expected == null) {
      assertNull(actual, name.toString());
    } else {
      assertFound(expected, expected.getName(), actual);
    }
  }

  @Test
  public void testAliasIsLookedUpByCandidateExportName() {
    final IEObjectDescription customer = export(OBJ_CUSTOMER);
    final RecordingContainer container = new RecordingContainer(export("obj_account"), customer);

    assertFound(customer, name(CUSTOMER), scope(IScope.NULLSCOPE, container, ALIAS_WITH_CANDIDATES).getSingleElement(name(CUSTOMER_UPPER_CASE)));
    assertEquals(List.of(CUSTOMER, OBJ_CUSTOMER), container.namedLookups);
    assertEquals(0, container.typeLookups);
  }

  @Test
  public void testMissIsLookedUpInParentWithoutEnumeration() {
    final IEObjectDescription parentElement = export(CUSTOMER);
    final RecordingContainer container = new RecordingContainer(export("obj_account"), export("OBJ_customer"));

    assertSame(parentElement, scope(new SimpleScope(List.of(parentElement)), container, ALIAS_WITH_CANDIDATES).getSingleElement(name(CUSTOMER)));
    assertEquals(0, container.typeLookups);
  }

  @Test
  public void testLookupsAreCached() {
    final RecordingContainer container = new RecordingContainer(export(OBJ_CUSTOMER));
    final IScope scope = scope(IScope.NULLSCOPE, container, ALIAS_WITH_CANDIDATES);

    scope.getSingleElement(name(CUSTOMER));
    scope.getSingleElement(name("Customer"));
    scope.getSingleElement(name(UNKNOWN));
    scope.getSingleElement(name("UNKNOWN"));

    assertEquals(List.of(CUSTOMER, OBJ_CUSTOMER, UNKNOWN, "obj_unknown"), container.namedLookups);
  }

  @Test
  public void testSeveralAliasesAreResolvedByEnumeration() {
    final IEObjectDescription upperCase = export("obj_CUSTOMER");
    final IEObjectDescription lowerCase = export(OBJ_CUSTOMER);
    final RecordingContainer container = new RecordingContainer(upperCase, lowerCase);

    assertFound(upperCase, name(CUSTOMER_UPPER_CASE), scope(IScope.NULLSCOPE, container, ALIAS_WITH_CANDIDATES).getSingleElement(name(CUSTOMER)));
    assertEquals(1, container.typeLookups);
  }

  @Test
  public void testUnknownCandidatesAreResolvedByEnumeration() {
    final IEObjectDescription address = export(CUSTOMER, "obj_address");
    final RecordingContainer container = new RecordingContainer(address);

    assertFound(address, name(CUSTOMER, ADDRESS), scope(IScope.NULLSCOPE, container, ALIAS_WITH_CANDIDATES).getSingleElement(name(CUSTOMER, ADDRESS)));
    assertEquals(1, container.typeLookups);
  }

  @Test
  public void testPrefixedScopeEnumerates() {
    final IEObjectDescription customer = export("a", OBJ_CUSTOMER);
    final RecordingContainer container = new RecordingContainer(customer);
    final IScope scope = new PrefixedContainerBasedScope("test", IScope.NULLSCOPE, container, newQuery(), List.of(NameFunctions.exportNameFunction(), ALIAS_WITH_CANDIDATES), name("a"), false, true);

    assertFound(customer, name(CUSTOMER), scope.getSingleElement(name(CUSTOMER)));
  }

  @Test
  public void testCandidatesAreAskedForLookupName() {
    final List<QualifiedName> askedNames = new ArrayList<>();
    final INameFunction recordingAlias = new AbstractNameFunction("RecordingAlias") {
      @Override
      public QualifiedName apply(final EObject from) {
        return null;
      }

      @Override
      public QualifiedName apply(final IEObjectDescription from) {
        return ALIAS.apply(from);
      }

      @Override
      public Collection<QualifiedName> candidateExportNames(final QualifiedName name) {
        askedNames.add(name);
        return ALIAS_WITH_CANDIDATES.candidateExportNames(name);
      }
    };
    final IEObjectDescription customer = export(OBJ_CUSTOMER);

    assertFound(customer, name(CUSTOMER), lookUp(new RecordingContainer(customer), newQuery(), true, CUSTOMER_UPPER_CASE, recordingAlias));
    assertEquals(List.of(name(CUSTOMER)), askedNames);
  }

  @Test
  public void testCaseSensitiveScopeLooksUpCandidatesCaseSensitively() {
    final IEObjectDescription customer = export(OBJ_CUSTOMER);
    final RecordingContainer container = new RecordingContainer(customer);

    assertFound(customer, name(CUSTOMER), lookUp(container, newQuery(), false, CUSTOMER, ALIAS_WITH_CANDIDATES));
    assertNull(lookUp(container, newQuery(), false, CUSTOMER_UPPER_CASE, ALIAS_WITH_CANDIDATES));
    assertEquals(List.of(CUSTOMER, OBJ_CUSTOMER, CUSTOMER_UPPER_CASE, "obj_CUSTOMER"), container.namedLookups);
    assertEquals(0, container.typeLookups);
  }

  @Test
  public void testCandidatesOutsideNamePatternAreNotLookedUp() {
    final IEObjectDescription customer = export(OBJ_CUSTOMER);
    final RecordingContainer container = new RecordingContainer(customer, export("obj_account"));
    final String namePattern = "obj_c*";

    assertFound(customer, name(CUSTOMER), lookUp(container, newQuery().name(namePattern), true, CUSTOMER, ALIAS_WITH_CANDIDATES));
    assertNull(lookUp(container, newQuery().name(namePattern), true, "account", ALIAS_WITH_CANDIDATES));
    assertEquals(List.of(OBJ_CUSTOMER), container.namedLookups);
    assertEquals(0, container.typeLookups);
  }

  @Test
  public void testNameFunctionWithoutCandidatesEnumerates() {
    final IEObjectDescription customer = export(OBJ_CUSTOMER);
    final RecordingContainer container = new RecordingContainer(customer);

    assertFound(customer, name(CUSTOMER), lookUp(container, newQuery(), true, CUSTOMER, ALIAS_WITH_CANDIDATES, ALIAS));
    assertEquals(1, container.typeLookups);
  }

  @ParameterizedTest
  @ValueSource(strings = {CUSTOMER, CUSTOMER_UPPER_CASE, OBJ_CUSTOMER, "OBJ_CUSTOMER", "obj_obj_customer", "account", "obj_account", "customer2", UNKNOWN})
  public void testLookupsAreThoseOfEnumeration(final String name) {
    assertSameAsEnumeration(name(name), export(OBJ_CUSTOMER), export("obj_obj_customer"), export("OBJ_account"), export("customer2"), export("obj_customer2"));
  }
}
