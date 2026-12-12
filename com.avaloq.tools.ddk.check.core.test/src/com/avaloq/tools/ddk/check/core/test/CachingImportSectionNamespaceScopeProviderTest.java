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
package com.avaloq.tools.ddk.check.core.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.xtext.common.types.TypesPackage;
import org.eclipse.xtext.linking.impl.ImportedNamesAdapter;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.EObjectDescription;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.scoping.IGlobalScopeProvider;
import org.eclipse.xtext.scoping.IScope;
import org.eclipse.xtext.scoping.IScopeProvider;
import org.eclipse.xtext.scoping.impl.AbstractDeclarativeScopeProvider;
import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.extensions.InjectionExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.avaloq.tools.ddk.check.CheckRuntimeModule;
import com.avaloq.tools.ddk.check.core.test.util.RegistryIsolatingCheckInjectorProvider;
import com.avaloq.tools.ddk.check.scoping.internal.CachingImportSectionNamespaceScopeProvider;
import com.google.common.base.Predicate;
import com.google.inject.Guice;
import com.google.inject.Inject;
import com.google.inject.Injector;
import com.google.inject.name.Named;
import com.google.inject.util.Modules;


/**
 * Tests that the Check import scope asks the global type scope once per name and resource.
 */
@InjectWith(RegistryIsolatingCheckInjectorProvider.class)
@ExtendWith(InjectionExtension.class)
@SuppressWarnings("nls")
public class CachingImportSectionNamespaceScopeProviderTest {

  private static final EReference TYPE_REFERENCE = TypesPackage.Literals.JVM_PARAMETERIZED_TYPE_REFERENCE__TYPE;
  private static final EReference OTHER_REFERENCE = EcorePackage.Literals.ETYPED_ELEMENT__ETYPE;
  private static final QualifiedName KNOWN = QualifiedName.create("known", "Type");
  private static final QualifiedName MISSING = QualifiedName.create("missing", "Type");
  private static final String ASKED_ONCE = "the global scope must be asked once";
  private static final String RECORDED = "the looked up name must be recorded as an imported name";

  @Inject
  @Named(AbstractDeclarativeScopeProvider.NAMED_DELEGATE)
  private IScopeProvider delegate;

  private final CountingGlobalScopeProvider global = new CountingGlobalScopeProvider();
  private Injector injector;
  private Probe provider;
  private Resource resource;

  @BeforeEach
  public void setUp() {
    injector = Guice.createInjector(Modules.override(new CheckRuntimeModule()).with(binder -> binder.bind(IGlobalScopeProvider.class).toInstance(global)));
    provider = injector.getInstance(Probe.class);
    resource = new ResourceImpl(URI.createURI("test.check"));
  }

  @Test
  public void runtimeInjectorBindsTheCachingProvider() {
    assertInstanceOf(CachingImportSectionNamespaceScopeProvider.class, delegate, "Check must scope types through the caching provider");
  }

  @Test
  public void knownNameIsLookedUpOnce() {
    IScope scope = provider.globalScope(resource, TYPE_REFERENCE);
    IEObjectDescription first = scope.getSingleElement(KNOWN);
    assertNotNull(first, "the type must be found");
    assertSame(first, scope.getSingleElement(KNOWN), "the remembered description must be returned");
    assertSame(first, scope.getElements(KNOWN).iterator().next(), "all lookups by name share the answer");
    assertEquals(1, global.lookups, ASKED_ONCE);
  }

  @Test
  public void missingNameIsLookedUpOnce() {
    IScope scope = provider.globalScope(resource, TYPE_REFERENCE);
    assertNull(scope.getSingleElement(MISSING), "the type must not be found");
    assertNull(scope.getSingleElement(MISSING), "the type must still not be found");
    assertEquals(1, global.lookups, ASKED_ONCE);
  }

  @Test
  public void answersAreSharedWithinAResource() {
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    assertEquals(1, global.lookups, "a second scope for the resource must reuse the answer");
  }

  @Test
  public void answersAreForgottenWhenTheResourceChanges() {
    IScope before = provider.globalScope(resource, TYPE_REFERENCE);
    before.getSingleElement(MISSING);
    resource.getContents().add(EcoreFactory.eINSTANCE.createEObject());
    IScope after = provider.globalScope(resource, TYPE_REFERENCE);
    after.getSingleElement(MISSING);
    assertNotSame(before, after, "a changed resource must get a new scope");
    assertEquals(2, global.lookups, "a changed resource must ask again");
  }

  @Test
  public void answersAreNotSharedBetweenResources() {
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    provider.globalScope(new ResourceImpl(URI.createURI("other.check")), TYPE_REFERENCE).getSingleElement(MISSING);
    assertEquals(2, global.lookups, "each resource must ask for itself");
  }

  @Test
  public void otherReferencesAreNotCached() {
    provider.globalScope(resource, OTHER_REFERENCE).getSingleElement(MISSING);
    provider.globalScope(resource, OTHER_REFERENCE).getSingleElement(MISSING);
    assertEquals(2, global.lookups, "only type scopes are cached");
  }

  @Test
  public void lookedUpNameIsRecorded() {
    ImportedNamesAdapter names = ImportedNamesAdapter.findOrInstall(resource);
    provider.setWrapper(names);
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    assertTrue(names.getImportedNames().contains(MISSING.toLowerCase()), RECORDED);
  }

  @Test
  public void nameIsRecordedAfterAnUnrecordedLookup() {
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    ImportedNamesAdapter names = ImportedNamesAdapter.findOrInstall(resource);
    provider.setWrapper(names);
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    assertTrue(names.getImportedNames().contains(MISSING.toLowerCase()), RECORDED);
  }

  @Test
  public void nameIsRecordedAfterAnUnrecordedLookupOfAnotherProvider() {
    injector.getInstance(Probe.class).globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    ImportedNamesAdapter names = ImportedNamesAdapter.findOrInstall(resource);
    provider.setWrapper(names);
    provider.globalScope(resource, TYPE_REFERENCE).getSingleElement(MISSING);
    assertTrue(names.getImportedNames().contains(MISSING.toLowerCase()), RECORDED);
  }

  /** Makes the global scope of the provider callable. */
  static class Probe extends CachingImportSectionNamespaceScopeProvider {

    IScope globalScope(final Resource context, final EReference reference) {
      return getGlobalScope(context, reference);
    }
  }

  /** Global scope with one element that counts the lookups by name. */
  static class CountingGlobalScopeProvider implements IGlobalScopeProvider {

    private final IEObjectDescription known = EObjectDescription.create(KNOWN, EcoreFactory.eINSTANCE.createEObject());
    private int lookups;

    @Override
    public IScope getScope(final Resource context, final EReference reference, final Predicate<IEObjectDescription> filter) {
      return new IScope() {

        @Override
        public IEObjectDescription getSingleElement(final QualifiedName name) {
          List<IEObjectDescription> elements = getElements(name);
          return elements.isEmpty() ? null : elements.get(0);
        }

        @Override
        public List<IEObjectDescription> getElements(final QualifiedName name) {
          lookups++;
          return KNOWN.equals(name) ? Collections.singletonList(known) : Collections.emptyList();
        }

        @Override
        public IEObjectDescription getSingleElement(final EObject object) {
          return null;
        }

        @Override
        public Iterable<IEObjectDescription> getElements(final EObject object) {
          return Collections.emptyList();
        }

        @Override
        public Iterable<IEObjectDescription> getAllElements() {
          return Collections.singletonList(known);
        }
      };
    }
  }

}
