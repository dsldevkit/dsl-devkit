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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.notify.Adapter;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.builder.clustering.CurrentDescriptions;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.EObjectDescription;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IReferenceDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.IResourceDescriptions;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsData;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.resource.ReferenceDescription;
import com.avaloq.tools.ddk.xtext.resource.SimpleResourceDescription;
import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptions2;
import com.avaloq.tools.ddk.xtext.resource.extensions.IResourceDescriptions2.ReferenceMatchPolicy;
import com.avaloq.tools.ddk.xtext.resource.extensions.NullResourceDescriptionsData;
import com.avaloq.tools.ddk.xtext.resource.extensions.ResourceDescriptions2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.inject.Guice;
import com.google.inject.Module;
import com.google.inject.name.Names;


/**
 * Tests how {@link CurrentDescriptions2.ResourceSetAware} finds the index of the build in progress on a resource set, and what it answers without one.
 */
@SuppressWarnings("nls")
public class CurrentDescriptions2Test {

  private static final URI INDEXED = URI.createURI("platform:/resource/project/a.test");
  private static final URI REFERENCING = URI.createURI("platform:/resource/project/b.test");
  private static final QualifiedName NAME = QualifiedName.create("model", "Exported");

  private EClass exportedObject;
  private IEObjectDescription exported;
  private IResourceDescription description;
  private IReferenceDescription reference;
  private IResourceDescription referencing;

  @BeforeEach
  public void setUp() {
    exportedObject = EcoreFactory.eINSTANCE.createEClass();
    new ResourceImpl(INDEXED).getContents().add(exportedObject);
    exported = EObjectDescription.create(NAME, exportedObject);
    description = new SimpleResourceDescription(INDEXED, List.of(exported));
    reference = new ReferenceDescription(REFERENCING.appendFragment("/"), exported.getEObjectURI(), EcorePackage.Literals.ECLASS__ESUPER_TYPES, REFERENCING.appendFragment("/"), 0);
    referencing = mock(IResourceDescription.class);
    when(referencing.getURI()).thenReturn(REFERENCING);
    when(referencing.getReferenceDescriptions()).thenReturn(List.of(reference));
  }

  @Test
  public void testAdapterAnswersDdkAndXtextKeys() {
    ResourceSet resourceSet = new ResourceSetImpl();
    CurrentDescriptions2 index = new CurrentDescriptions2(resourceSet, new ResourceDescriptionsData(List.of(description)));

    assertTrue(index.isAdapterForType(CurrentDescriptions2.class), "the index answers the DDK key");
    assertTrue(index.isAdapterForType(CurrentDescriptions.class), "the index answers the Xtext key");
    assertFalse(index.isAdapterForType(IResourceDescriptions.class), "the index answers no other key");
    assertSame(index, EcoreUtil.getAdapter(resourceSet.eAdapters(), CurrentDescriptions2.class), "the index is found by the DDK key");
    assertSame(index, EcoreUtil.getAdapter(resourceSet.eAdapters(), CurrentDescriptions.class), "the index is found by the Xtext key");
  }

  @Test
  public void testFindsCurrentDescriptions2AsDelegate() {
    ResourceSet resourceSet = new ResourceSetImpl();
    CurrentDescriptions2 index = new CurrentDescriptions2(resourceSet, new ResourceDescriptionsData(List.of(description)));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertSame(index, aware.getDelegate(), "the delegate is the index of the build itself");
    assertSame(resourceSet, aware.getResourceSet(), "the resource set is the context");
    assertFalse(aware.isEmpty(), "the index of the build is not empty");
    assertSame(description, aware.getResourceDescription(INDEXED), "lookups go to the index of the build");
    assertSame(description, Iterables.getOnlyElement(aware.getAllResourceDescriptions()), "iteration goes to the index of the build");
    assertTrue(aware.getAllURIs().contains(INDEXED), "the URIs come from the index of the build");
  }

  @Test
  public void testQueriesGoToCurrentDescriptions2() {
    ResourceSet resourceSet = new ResourceSetImpl();
    CurrentDescriptions2 index = new CurrentDescriptions2(resourceSet, new ResourceDescriptionsData(List.of(description, referencing)));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertSame(index, aware.getDelegate(), "the queries are answered by the index of the build");
    assertQueriesFindTheIndexedData(aware);
  }

  @Test
  public void testQueriesGoToForeignAdapter() {
    ResourceSet resourceSet = new ResourceSetImpl();
    resourceSet.eAdapters().add(new ForeignDescriptions(CurrentDescriptions2.class, description, referencing));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertInstanceOf(ResourceDescriptions2.class, aware.getDelegate(), "the queries are answered by the wrapped foreign index");
    assertQueriesFindTheIndexedData(aware);
  }

  @Test
  public void testContextMayBeAResourceOfTheResourceSet() {
    ResourceSet resourceSet = new ResourceSetImpl();
    Resource resource = new ResourceImpl(INDEXED);
    resourceSet.getResources().add(resource);
    CurrentDescriptions2 index = new CurrentDescriptions2(resourceSet, new ResourceDescriptionsData(List.of(description)));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resource);

    assertSame(index, aware.getDelegate(), "the index is found from a resource of the resource set");
    assertSame(resourceSet, aware.getResourceSet(), "the resource set is that of the context");
  }

  @Test
  public void testWrapsForeignAdapter() {
    ResourceSet resourceSet = new ResourceSetImpl();
    resourceSet.eAdapters().add(new ForeignDescriptions(CurrentDescriptions2.class, description));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertInstanceOf(ResourceDescriptions2.class, aware.getDelegate(), "a foreign index is wrapped");
    assertSame(description, aware.getDelegate().getResourceDescription(INDEXED), "the wrapper reads the foreign index");
    assertSame(description, aware.getResourceDescription(INDEXED), "lookups go to the foreign index");
    assertFalse(aware.isEmpty(), "the foreign index is not empty");
    assertTrue(aware.getAllURIs().contains(INDEXED), "the URIs come from the foreign index");
  }

  @Test
  public void testFindsXtextAdapter() {
    ResourceSet resourceSet = new ResourceSetImpl();
    CurrentDescriptions stock = new CurrentDescriptions(resourceSet, new ResourceDescriptionsData(List.of(description, referencing)));
    assertFalse(stock.isAdapterForType(CurrentDescriptions2.class), "the Xtext index does not answer the DDK key");

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertInstanceOf(ResourceDescriptions2.class, aware.getDelegate(), "the Xtext index is wrapped");
    assertSame(description, aware.getDelegate().getResourceDescription(INDEXED), "the wrapper reads the Xtext index");
    assertSame(resourceSet, aware.getResourceSet(), "the resource set is the context of the Xtext index");
    assertFalse(aware.isEmpty(), "the Xtext index is not empty");
    assertSame(description, aware.getResourceDescription(INDEXED), "a resource description is found in the Xtext index");
    assertEquals(List.of(description, referencing), ImmutableList.copyOf(aware.getAllResourceDescriptions()), "iteration goes to the Xtext index");
    assertQueriesFindTheIndexedData(aware);
  }

  @Test
  public void testFirstAdapterWins() {
    ResourceSet xtextFirst = new ResourceSetImpl();
    new CurrentDescriptions(xtextFirst, new ResourceDescriptionsData(List.of(description)));
    new CurrentDescriptions2(xtextFirst, new ResourceDescriptionsData(List.of()));
    CurrentDescriptions2.ResourceSetAware awareOfXtextFirst = new CurrentDescriptions2.ResourceSetAware();
    awareOfXtextFirst.setContext(xtextFirst);

    assertInstanceOf(ResourceDescriptions2.class, awareOfXtextFirst.getDelegate(), "the Xtext index is first in the adapters");
    assertSame(description, awareOfXtextFirst.getResourceDescription(INDEXED), "lookups go to the Xtext index");

    ResourceSet ddkFirst = new ResourceSetImpl();
    CurrentDescriptions2 index = new CurrentDescriptions2(ddkFirst, new ResourceDescriptionsData(List.of(description)));
    new CurrentDescriptions(ddkFirst, new ResourceDescriptionsData(List.of()));
    CurrentDescriptions2.ResourceSetAware awareOfDdkFirst = new CurrentDescriptions2.ResourceSetAware();
    awareOfDdkFirst.setContext(ddkFirst);

    assertSame(index, awareOfDdkFirst.getDelegate(), "the DDK index is first in the adapters");
    assertSame(description, awareOfDdkFirst.getResourceDescription(INDEXED), "lookups go to the DDK index");
  }

  @Test
  public void testIgnoresIndexWhichIsNotOfABuild() {
    ResourceSet resourceSet = new ResourceSetImpl();
    resourceSet.eAdapters().add(new ForeignDescriptions(IResourceDescriptions.class, description));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertInstanceOf(NullResourceDescriptionsData.class, aware.getDelegate(), "an index which answers neither builder key is not found");
    assertThrows(IllegalStateException.class, aware::isEmpty, "the resource set has no index of a build");
  }

  @Test
  public void testSkipsUnrelatedResourceSetAwareIndex() {
    ResourceSet resourceSet = new ResourceSetImpl();
    Adapter unrelated = mock(Adapter.class, withSettings().extraInterfaces(IResourceDescriptions.IResourceSetAware.class));
    resourceSet.eAdapters().add(unrelated);
    CurrentDescriptions2 index = new CurrentDescriptions2(resourceSet, new ResourceDescriptionsData(List.of(description)));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertSame(index, aware.getDelegate(), "a resource-set-aware adapter without a builder key must not hide the build index");
    assertSame(description, aware.getResourceDescription(INDEXED));
  }

  @Test
  public void testSkipsUnrelatedIndexBeforeXtextBuild() {
    ResourceSet resourceSet = new ResourceSetImpl();
    Adapter unrelated = mock(Adapter.class, withSettings().extraInterfaces(IResourceDescriptions.IResourceSetAware.class));
    resourceSet.eAdapters().add(unrelated);
    new CurrentDescriptions(resourceSet, new ResourceDescriptionsData(List.of(description)));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertSame(description, aware.getResourceDescription(INDEXED), "an unrelated index must not hide the Xtext build index");
  }

  @Test
  public void testSkipsAdapterWhichIsNoIndex() {
    ResourceSet resourceSet = new ResourceSetImpl();
    Adapter noIndex = mock(Adapter.class);
    when(noIndex.isAdapterForType(CurrentDescriptions2.class)).thenReturn(true);
    resourceSet.eAdapters().add(noIndex);
    CurrentDescriptions2 index = new CurrentDescriptions2(resourceSet, new ResourceDescriptionsData(List.of(description)));

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertSame(index, aware.getDelegate(), "an adapter which answers the DDK key but is no index is skipped");
  }

  @Test
  public void testOrdinaryQueriesFailWithoutIndex() {
    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(new ResourceSetImpl());

    assertThrows(IllegalStateException.class, () -> aware.getAllResourceDescriptions(), "without an index the resource descriptions cannot be listed");
    assertThrows(IllegalStateException.class, () -> aware.getResourceDescription(INDEXED), "without an index no resource description can be looked up");
    assertThrows(IllegalStateException.class, () -> aware.isEmpty(), "without an index it cannot be empty");
    assertThrows(IllegalStateException.class, () -> aware.getExportedObjects(), "without an index the exported objects cannot be listed");
    assertThrows(IllegalStateException.class, () -> aware.getExportedObjects(EcorePackage.Literals.ECLASS, NAME, false), "without an index no exported object can be found by type and name");
    assertThrows(IllegalStateException.class, () -> aware.getExportedObjectsByType(EcorePackage.Literals.ECLASS), "without an index no exported object can be found by type");
    assertThrows(IllegalStateException.class, () -> aware.getExportedObjectsByObject(exportedObject), "without an index no exported object can be found by its object");
  }

  @Test
  public void testDdkQueriesAreEmptyWithoutIndex() {
    ResourceSet resourceSet = new ResourceSetImpl();

    CurrentDescriptions2.ResourceSetAware aware = new CurrentDescriptions2.ResourceSetAware();
    aware.setContext(resourceSet);

    assertInstanceOf(NullResourceDescriptionsData.class, aware.getDelegate(), "without an index the delegate is the null data");
    assertTrue(aware.getDelegate().isEmpty(), "the null data is empty");
    assertSame(resourceSet, aware.getResourceSet(), "the resource set is the context also without an index");
    assertTrue(aware.getAllURIs().isEmpty(), "without an index there are no URIs");
    assertTrue(Iterables.isEmpty(aware.findAllReferencingResources(Set.of(description), ReferenceMatchPolicy.REFERENCES)), "without an index no resource references a resource");
    assertTrue(Iterables.isEmpty(aware.findExactReferencingResources(Set.of(exported), ReferenceMatchPolicy.REFERENCES)), "without an index no resource references an object");
    assertTrue(Iterables.isEmpty(aware.findReferencesToObjects(Set.of(exported.getEObjectURI()))), "without an index there are no references to an object");

    CurrentDescriptions2.ResourceSetAware other = new CurrentDescriptions2.ResourceSetAware();
    other.setContext(resourceSet);

    assertNotSame(aware.getDelegate(), other.getDelegate(), "every context-aware instance has its own null data");
  }

  @Test
  public void testBuilderScopeOfResourceDescriptionsProviderFindsTheIndex() {
    Module module = binder -> binder.bind(IResourceDescriptions.class).annotatedWith(Names.named(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE)).to(CurrentDescriptions2.ResourceSetAware.class);
    ResourceDescriptionsProvider provider = Guice.createInjector(module).getInstance(ResourceDescriptionsProvider.class);

    ResourceSet ddkBuild = new ResourceSetImpl();
    ddkBuild.getLoadOptions().put(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE, Boolean.TRUE);
    CurrentDescriptions2 ddkIndex = new CurrentDescriptions2(ddkBuild, new ResourceDescriptionsData(List.of(description)));

    IResourceDescriptions ofDdkBuild = provider.getResourceDescriptions(ddkBuild);

    assertSame(ddkIndex, assertInstanceOf(CurrentDescriptions2.ResourceSetAware.class, ofDdkBuild, "the builder scope is the context-aware index").getDelegate(), "the context is the resource set of the DDK build");
    assertSame(exported, Iterables.getOnlyElement(ofDdkBuild.getExportedObjects(EcorePackage.Literals.ECLASS, NAME, false)), "an object exported in the DDK index is found by name");

    ResourceSet xtextBuild = new ResourceSetImpl();
    xtextBuild.getLoadOptions().put(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE, Boolean.TRUE);
    new CurrentDescriptions(xtextBuild, new ResourceDescriptionsData(List.of(description)));

    IResourceDescriptions ofXtextBuild = provider.getResourceDescriptions(xtextBuild);

    assertNotSame(ofDdkBuild, ofXtextBuild, "every lookup gives a new context-aware index");
    assertSame(exported, Iterables.getOnlyElement(ofXtextBuild.getExportedObjects(EcorePackage.Literals.ECLASS, NAME, false)), "an object exported in the Xtext index is found by name");
  }

  /**
   * Asserts that every query of the given index finds the exported object, and the reference to it, of the test fixture.
   *
   * @param aware
   *          the index under test, must not be {@code null}
   */
  private void assertQueriesFindTheIndexedData(final IResourceDescriptions2 aware) {
    assertSame(exported, Iterables.getOnlyElement(aware.getExportedObjects()), "all exported objects are found");
    assertSame(exported, Iterables.getOnlyElement(aware.getExportedObjects(EcorePackage.Literals.ECLASS, NAME, false)), "an exported object is found by type and name");
    assertTrue(Iterables.isEmpty(aware.getExportedObjects(EcorePackage.Literals.EPACKAGE, NAME, false)), "an exported object is not found by another type and its name");
    QualifiedName upperCaseName = NAME.toUpperCase();
    assertSame(exported, Iterables.getOnlyElement(aware.getExportedObjects(EcorePackage.Literals.ECLASS, upperCaseName, true)), "an exported object is found by name ignoring case");
    assertTrue(Iterables.isEmpty(aware.getExportedObjects(EcorePackage.Literals.ECLASS, upperCaseName, false)), "an exported object is not found by name in another case");
    assertSame(exported, Iterables.getOnlyElement(aware.getExportedObjectsByType(EcorePackage.Literals.ECLASS)), "an exported object is found by type");
    assertTrue(Iterables.isEmpty(aware.getExportedObjectsByType(EcorePackage.Literals.EPACKAGE)), "an exported object is not found by another type");
    assertSame(exported, Iterables.getOnlyElement(aware.getExportedObjectsByObject(exportedObject)), "an exported object is found by its object");
    assertEquals(Set.of(INDEXED, REFERENCING), aware.getAllURIs(), "the URIs of all resource descriptions are found");
    assertSame(referencing, Iterables.getOnlyElement(aware.findAllReferencingResources(Set.of(description), ReferenceMatchPolicy.REFERENCES)), "the resource referencing a resource is found");
    assertSame(referencing, Iterables.getOnlyElement(aware.findExactReferencingResources(Set.of(exported), ReferenceMatchPolicy.REFERENCES)), "the resource referencing an object is found");
    assertSame(reference, Iterables.getOnlyElement(aware.findReferencesToObjects(Set.of(exported.getEObjectURI()))), "the reference to an object is found");
  }

  /**
   * An index on the resource set which answers the given key but is neither an {@code IResourceDescriptions2} nor an {@code IResourceSetAware}.
   */
  private static final class ForeignDescriptions extends AdapterImpl implements IResourceDescriptions {

    private final Object key;
    private final ResourceDescriptionsData data;

    ForeignDescriptions(final Object key, final IResourceDescription... descriptions) {
      this.key = key;
      data = new ResourceDescriptionsData(List.of(descriptions));
    }

    @Override
    public boolean isAdapterForType(final Object type) {
      return key.equals(type);
    }

    @Override
    public boolean isEmpty() {
      return data.isEmpty();
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjects() {
      return data.getExportedObjects();
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjects(final EClass type, final QualifiedName name, final boolean ignoreCase) {
      return data.getExportedObjects(type, name, ignoreCase);
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjectsByType(final EClass type) {
      return data.getExportedObjectsByType(type);
    }

    @Override
    public Iterable<IEObjectDescription> getExportedObjectsByObject(final EObject object) {
      return data.getExportedObjectsByObject(object);
    }

    @Override
    public Iterable<IResourceDescription> getAllResourceDescriptions() {
      return data.getAllResourceDescriptions();
    }

    @Override
    public IResourceDescription getResourceDescription(final URI uri) {
      return data.getResourceDescription(uri);
    }
  }

}
