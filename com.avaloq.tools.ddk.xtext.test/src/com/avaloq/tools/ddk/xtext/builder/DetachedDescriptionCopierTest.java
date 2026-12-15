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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.EObjectDescription;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IReferenceDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.impl.AbstractResourceDescription;
import org.eclipse.xtext.resource.impl.AliasedEObjectDescription;
import org.eclipse.xtext.resource.impl.DefaultReferenceDescription;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.resource.DetachableEObjectDescription;
import com.avaloq.tools.ddk.xtext.resource.DetachableEObjectDescription.DetachedEObjectDescription;
import com.avaloq.tools.ddk.xtext.resource.IDetachableDescription;
import com.avaloq.tools.ddk.xtext.resource.ReferenceDescription;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.inject.Guice;


/**
 * Tests the default {@link IDescriptionCopier}: its copies equal their source and do not depend on the source or on its resource.
 */
@SuppressWarnings("nls")
public class DetachedDescriptionCopierTest {

  private static final URI RESOURCE_URI = URI.createURI("platform:/resource/project/model.ecore");
  private static final URI OTHER_RESOURCE_URI = URI.createURI("platform:/resource/project/other.ecore");
  private static final URI PACKAGE_URI = RESOURCE_URI.appendFragment("/");
  private static final URI BASE_URI = RESOURCE_URI.appendFragment("//Base");
  private static final URI DERIVED_URI = RESOURCE_URI.appendFragment("//Derived");
  private static final QualifiedName BASE_NAME = QualifiedName.create("model", "Base");
  private static final QualifiedName DERIVED_NAME = QualifiedName.create("model", "Derived");
  private static final List<QualifiedName> IMPORTED_NAMES = List.of(QualifiedName.create("other", "zulu"), QualifiedName.create("other", "alpha"), QualifiedName.create("other", "zulu"));
  private static final int INDEX_IN_LIST = 3;
  private static final String NULL_VALUE_KEY = "empty";
  private static final String NULL_KEY_VALUE = "nameless";
  private static final String CHANGED_KEY = "mid";
  private static final String ADDED_KEY = "late";

  private final IDescriptionCopier copier = new DetachedDescriptionCopier();

  private Resource resource;
  private EClass base;
  private EClass derived;
  private Map<String, String> baseUserData;

  @BeforeEach
  public void setUp() {
    base = EcoreFactory.eINSTANCE.createEClass();
    base.setName("Base");
    derived = EcoreFactory.eINSTANCE.createEClass();
    derived.setName("Derived");
    derived.getESuperTypes().add(base);
    EPackage model = EcoreFactory.eINSTANCE.createEPackage();
    model.setName("model");
    model.getEClassifiers().add(base);
    model.getEClassifiers().add(derived);
    resource = new ResourceImpl(RESOURCE_URI);
    new ResourceSetImpl().getResources().add(resource);
    resource.getContents().add(model);

    baseUserData = new LinkedHashMap<>();
    baseUserData.put("zeta", "last letter first");
    baseUserData.put("alpha", "");
    baseUserData.put(CHANGED_KEY, "value");
  }

  @Test
  public void testIsTheDefaultImplementation() {
    assertInstanceOf(DetachedDescriptionCopier.class, Guice.createInjector().getInstance(IDescriptionCopier.class), "the default copier is bound by default");
  }

  @Test
  public void testCopyEqualsSourceFieldByField() {
    IResourceDescription source = newSource();

    IResourceDescription copy = copier.copy(source);

    assertNotSame(source, copy, "the copy is another object");
    assertEquals(source.getURI(), copy.getURI(), "the URI is copied");
    assertFalse(copy.isEmpty(), "the copy has exported objects");
    List<IEObjectDescription> sourceObjects = ImmutableList.copyOf(source.getExportedObjects());
    List<IEObjectDescription> copiedObjects = ImmutableList.copyOf(copy.getExportedObjects());
    assertEquals(2, copiedObjects.size(), "all exported objects are copied");
    for (int i = 0; i < sourceObjects.size(); i++) {
      IEObjectDescription sourceObject = sourceObjects.get(i);
      IEObjectDescription copiedObject = copiedObjects.get(i);
      assertNotSame(sourceObject, copiedObject, "the exported object is another object");
      assertEquals(sourceObject.getName(), copiedObject.getName(), "the name is copied");
      assertEquals(sourceObject.getQualifiedName(), copiedObject.getQualifiedName(), "the qualified name is copied");
      assertSame(sourceObject.getEClass(), copiedObject.getEClass(), "the EClass is copied");
      assertEquals(sourceObject.getEObjectURI(), copiedObject.getEObjectURI(), "the EObject URI is copied");
      assertArrayEquals(sourceObject.getUserDataKeys(), copiedObject.getUserDataKeys(), "the user data keys are copied in their order");
      for (String key : sourceObject.getUserDataKeys()) {
        assertEquals(sourceObject.getUserData(key), copiedObject.getUserData(key), "the user data value is copied");
      }
    }
    List<IReferenceDescription> sourceReferences = ImmutableList.copyOf(source.getReferenceDescriptions());
    List<IReferenceDescription> copiedReferences = ImmutableList.copyOf(copy.getReferenceDescriptions());
    assertEquals(1, copiedReferences.size(), "all reference descriptions are copied");
    for (int i = 0; i < sourceReferences.size(); i++) {
      IReferenceDescription sourceReference = sourceReferences.get(i);
      IReferenceDescription copiedReference = copiedReferences.get(i);
      assertNotSame(sourceReference, copiedReference, "the reference description is another object");
      assertEquals(sourceReference.getSourceEObjectUri(), copiedReference.getSourceEObjectUri(), "the source URI is copied");
      assertEquals(sourceReference.getTargetEObjectUri(), copiedReference.getTargetEObjectUri(), "the target URI is copied");
      assertEquals(sourceReference.getContainerEObjectURI(), copiedReference.getContainerEObjectURI(), "the container URI is copied");
      assertSame(sourceReference.getEReference(), copiedReference.getEReference(), "the EReference is copied");
      assertEquals(sourceReference.getIndexInList(), copiedReference.getIndexInList(), "the index is copied");
    }
    assertEquals(ImmutableList.copyOf(source.getImportedNames()), ImmutableList.copyOf(copy.getImportedNames()), "the imported names are copied in their order");
  }

  @Test
  public void testCopyStaysValidAfterSourceIsUnloaded() {
    IResourceDescription source = newSource();
    final IResourceDescription copy = copier.copy(source);

    resource.unload();
    assertFalse(resource.isLoaded(), "the source resource is unloaded");
    assertTrue(base.eIsProxy(), "the source object is unloaded");
    assertThrows(IllegalStateException.class, source::getURI, "the source cannot be read any more");

    assertEquals(RESOURCE_URI, copy.getURI(), "the URI is still there");
    assertFalse(copy.isEmpty(), "the copy still has exported objects");
    List<IEObjectDescription> objects = ImmutableList.copyOf(copy.getExportedObjects());
    assertEquals(2, objects.size(), "all exported objects are still there");
    assertObject(objects.get(0), BASE_NAME, BASE_URI, baseUserData);
    assertObject(objects.get(1), DERIVED_NAME, DERIVED_URI, Map.of());
    EObject proxy = objects.get(0).getEObjectOrProxy();
    assertNotSame(base, proxy, "the copy does not hold the source object");
    assertTrue(proxy.eIsProxy(), "the copy gives a proxy");
    assertNull(proxy.eResource(), "the proxy is in no resource");
    assertSame(EcorePackage.Literals.ECLASS, proxy.eClass(), "the proxy has the EClass of the source object");
    assertEquals(BASE_URI, EcoreUtil.getURI(proxy), "the proxy has the URI of the source object");
    assertSame(objects.get(1), Iterables.getOnlyElement(copy.getExportedObjects(EcorePackage.Literals.ECLASS, DERIVED_NAME, false)), "lookup by name still works");
    assertEquals(objects, ImmutableList.copyOf(copy.getExportedObjectsByType(EcorePackage.Literals.ECLASSIFIER)), "lookup by type still works");
    assertSame(objects.get(0), Iterables.getOnlyElement(copy.getExportedObjectsByObject(proxy)), "lookup by object still works");

    assertReference(Iterables.getOnlyElement(copy.getReferenceDescriptions()));

    assertEquals(IMPORTED_NAMES, ImmutableList.copyOf(copy.getImportedNames()), "the imported names are still there");
  }

  @Test
  public void testCopyCannotBeChanged() {
    IResourceDescription copy = copier.copy(newSource());

    assertThrows(UnsupportedOperationException.class, () -> ((List<IEObjectDescription>) copy.getExportedObjects()).clear(), "the exported objects cannot be changed");
  }

  @Test
  public void testCopyOfCopyIsTheSameInstance() {
    IResourceDescription copy = copier.copy(newSource());

    assertSame(copy, copier.copy(copy), "a copy is not copied again");
  }

  @Test
  public void testCopiesHaveIdentityEquality() {
    IResourceDescription source = newSource();
    IResourceDescription first = copier.copy(source);
    IResourceDescription second = copier.copy(source);

    assertNotSame(first, second, "every copy of a source is a new object");
    assertNotEquals(first, second, "two copies of the same source are not equal");
    assertNotEquals(Iterables.get(first.getExportedObjects(), 0), Iterables.get(second.getExportedObjects(), 0), "two copies of the same exported object are not equal");
  }

  @Test
  public void testDdkDescriptionsAreCopied() {
    IEObjectDescription detachable = DetachableEObjectDescription.create(BASE_NAME, base, baseUserData);
    IReferenceDescription detached = new ReferenceDescription(derived, base, EcorePackage.Literals.ECLASS__ESUPER_TYPES, PACKAGE_URI, INDEX_IN_LIST);
    IResourceDescription source = new TestResourceDescription(RESOURCE_URI, List.of(detachable), List.of(detached), IMPORTED_NAMES);

    IResourceDescription copy = copier.copy(source);
    resource.unload();

    IEObjectDescription object = Iterables.getOnlyElement(copy.getExportedObjects());
    assertInstanceOf(DetachedEObjectDescription.class, object, "a detachable exported object is copied to a detached one");
    assertObject(object, BASE_NAME, BASE_URI, baseUserData);
    assertNotSame(base, object.getEObjectOrProxy(), "the detached object does not hold the source object");
    IEObjectDescription objectCopy = copier.copy(object);
    assertNotSame(object, objectCopy, "the copy of an exported object is copied to another object");
    assertObject(objectCopy, BASE_NAME, BASE_URI, baseUserData);
    assertSame(detached, Iterables.getOnlyElement(copy.getReferenceDescriptions()), "a DDK reference description is not copied again");
    assertEquals(IMPORTED_NAMES, ImmutableList.copyOf(copy.getImportedNames()), "the imported names are copied");
  }

  @Test
  public void testSingleObjectCopyKeepsItsUri() {
    IEObjectDescription copy = copier.copy(guarded(IEObjectDescription.class, EObjectDescription.create(BASE_NAME, base, baseUserData)));

    resource.unload();

    assertObject(copy, BASE_NAME, BASE_URI, baseUserData);
  }

  @Test
  public void testCopyMovesObjectOfAnotherResourceToTheDescribedResource() {
    EClass foreign = EcoreFactory.eINSTANCE.createEClass();
    foreign.setName("Foreign");
    Resource other = new ResourceImpl(OTHER_RESOURCE_URI);
    resource.getResourceSet().getResources().add(other);
    other.getContents().add(foreign);
    IEObjectDescription exported = EObjectDescription.create(QualifiedName.create("model", "Foreign"), foreign);
    IResourceDescription source = new TestResourceDescription(RESOURCE_URI, List.of(exported), List.of(), List.of());

    IResourceDescription copy = copier.copy(source);

    assertEquals(RESOURCE_URI, copy.getURI(), "the copy describes the same resource");
    IEObjectDescription object = Iterables.getOnlyElement(copy.getExportedObjects());
    assertEquals(OTHER_RESOURCE_URI.appendFragment(PACKAGE_URI.fragment()), exported.getEObjectURI(), "the source object is in another resource");
    assertEquals(PACKAGE_URI, object.getEObjectURI(), "the EObject URI is the URI of the described resource with the fragment of the source object");
    assertEquals(PACKAGE_URI, EcoreUtil.getURI(object.getEObjectOrProxy()), "the proxy has the URI in the described resource");
  }

  @Test
  public void testCopyGivesObjectsTheUriOfTheirDescription() {
    URI pluginUri = URI.createURI("platform:/plugin/project/model.ecore");
    IEObjectDescription exported = new DetachedEObjectDescription(BASE_NAME, pluginUri.appendFragment(BASE_URI.fragment()), EcorePackage.Literals.ECLASS, Map.of());
    IResourceDescription source = new TestResourceDescription(RESOURCE_URI, List.of(exported), List.of(), List.of());

    IResourceDescription copy = copier.copy(source);

    assertEquals(RESOURCE_URI, copy.getURI(), "the copy has the URI of the description");
    IEObjectDescription object = Iterables.getOnlyElement(copy.getExportedObjects());
    assertEquals(pluginUri, exported.getEObjectURI().trimFragment(), "the source object has a plug-in URI");
    assertEquals(BASE_URI, object.getEObjectURI(), "the EObject URI is the URI of the description with the fragment of the source object");
    assertEquals(BASE_URI, EcoreUtil.getURI(object.getEObjectOrProxy()), "the proxy has the same URI");
  }

  @Test
  public void testObjectCopyHasTheAliasAsName() {
    QualifiedName alias = QualifiedName.create("alias");

    IEObjectDescription copy = copier.copy(new AliasedEObjectDescription(alias, EObjectDescription.create(BASE_NAME, base)));

    assertEquals(alias, copy.getName(), "the name of the copy is the alias");
    assertEquals(alias, copy.getQualifiedName(), "the qualified name of the copy is the alias");
    assertEquals(BASE_URI, copy.getEObjectURI(), "the EObject URI of the aliased object is copied");
  }

  @Test
  public void testObjectCopyKeepsNullUserData() {
    Map<String, String> userData = new HashMap<>();
    userData.put(NULL_VALUE_KEY, null);

    IEObjectDescription copy = copier.copy(EObjectDescription.create(BASE_NAME, base, userData));

    assertArrayEquals(new String[] {NULL_VALUE_KEY}, copy.getUserDataKeys(), "the key of a null value is copied");
    assertNull(copy.getUserData(NULL_VALUE_KEY), "the null value is copied");
  }

  @Test
  public void testDetachableObjectCopyKeepsNullUserData() {
    Map<String, String> userData = new HashMap<>();
    userData.put(NULL_VALUE_KEY, null);

    IEObjectDescription copy = copier.copy(DetachableEObjectDescription.create(BASE_NAME, base, userData));

    assertArrayEquals(new String[] {NULL_VALUE_KEY}, copy.getUserDataKeys(), "the key of a null value of a detachable object is copied");
    assertNull(copy.getUserData(NULL_VALUE_KEY), "the null value of a detachable object is copied");
  }

  @Test
  public void testDetachableObjectCopyHasTheAliasAsName() {
    QualifiedName alias = QualifiedName.create("alias");
    IEObjectDescription source = new AliasedDetachableDescription(alias, BASE_NAME, base);
    assertEquals(BASE_NAME, source.getQualifiedName(), "the source has another qualified name than its alias");

    IEObjectDescription copy = copier.copy(source);

    assertEquals(alias, copy.getName(), "the name of the copy is the name of the source");
    assertEquals(alias, copy.getQualifiedName(), "the qualified name of the copy is the name of the source");
    assertEquals(BASE_URI, copy.getEObjectURI(), "the EObject URI of the detachable object is copied");
  }

  @Test
  public void testDetachedObjectCopyIsASnapshot() {
    Map<String, String> userData = new LinkedHashMap<>(baseUserData);
    IEObjectDescription source = new DetachedEObjectDescription(BASE_NAME, BASE_URI, EcorePackage.Literals.ECLASS, userData);

    IEObjectDescription copy = copier.copy(source);
    String changed = "changed";
    userData.put(CHANGED_KEY, changed);
    userData.put(ADDED_KEY, changed);

    assertNotSame(source, copy, "a detached exported object is copied to another object");
    assertEquals(changed, source.getUserData(CHANGED_KEY), "the source reads the changed map");
    assertObject(copy, BASE_NAME, BASE_URI, baseUserData);
    assertNull(copy.getUserData(ADDED_KEY), "user data added to the source afterwards is not in the copy");
  }

  @Test
  public void testObjectCopyKeepsNullUserDataKey() {
    Map<String, String> userData = new HashMap<>();
    userData.put(null, NULL_KEY_VALUE);

    IEObjectDescription copy = copier.copy(EObjectDescription.create(BASE_NAME, base, userData));

    assertArrayEquals(new String[] {null}, copy.getUserDataKeys(), "the null key is copied");
    assertEquals(NULL_KEY_VALUE, copy.getUserData(null), "the value of the null key is copied");
  }

  @Test
  public void testSingleReferenceCopy() {
    IReferenceDescription source = guarded(IReferenceDescription.class, new DefaultReferenceDescription(derived, base, EcorePackage.Literals.ECLASS__ESUPER_TYPES, INDEX_IN_LIST, PACKAGE_URI));

    IReferenceDescription copy = copier.copy(source);
    resource.unload();

    assertNotSame(source, copy, "a single reference description is copied to another object");
    assertReference(copy);
  }

  @Test
  public void testDdkReferenceIsReused() {
    IReferenceDescription source = new ReferenceDescription(derived, base, EcorePackage.Literals.ECLASS__ESUPER_TYPES, PACKAGE_URI, INDEX_IN_LIST);

    IReferenceDescription copy = copier.copy(source);
    resource.unload();

    assertSame(source, copy, "a DDK reference description is not copied");
    assertReference(copy);
  }

  @Test
  public void testOtherReferenceIsRebuilt() {
    IReferenceDescription source = new DetachableReference(new DefaultReferenceDescription(derived, base, EcorePackage.Literals.ECLASS__ESUPER_TYPES, INDEX_IN_LIST, PACKAGE_URI));

    IReferenceDescription copy = copier.copy(source);
    resource.unload();

    assertNotSame(source, copy, "another reference description is copied to another object");
    assertInstanceOf(ReferenceDescription.class, copy, "the copy is a DDK reference description");
    assertReference(copy);
  }

  private static void assertObject(final IEObjectDescription object, final QualifiedName name, final URI uri, final Map<String, String> userData) {
    assertEquals(name, object.getName(), "the name is as in the source");
    assertEquals(name, object.getQualifiedName(), "the qualified name is as in the source");
    assertSame(EcorePackage.Literals.ECLASS, object.getEClass(), "the EClass is as in the source");
    assertEquals(uri, object.getEObjectURI(), "the EObject URI is as in the source");
    assertArrayEquals(userData.keySet().toArray(), object.getUserDataKeys(), "the user data keys are as in the source");
    userData.forEach((key, value) -> assertEquals(value, object.getUserData(key), "the user data value is as in the source"));
    assertNull(object.getUserData("unknown"), "there is no other user data");
  }

  private static void assertReference(final IReferenceDescription reference) {
    assertEquals(DERIVED_URI, reference.getSourceEObjectUri(), "the source URI is as in the source");
    assertEquals(BASE_URI, reference.getTargetEObjectUri(), "the target URI is as in the source");
    assertEquals(PACKAGE_URI, reference.getContainerEObjectURI(), "the container URI is as in the source");
    assertSame(EcorePackage.Literals.ECLASS__ESUPER_TYPES, reference.getEReference(), "the EReference is as in the source");
    assertEquals(INDEX_IN_LIST, reference.getIndexInList(), "the index is as in the source");
  }

  /**
   * Creates a resource description over the loaded test resource, which cannot be read any more once the resource is unloaded.
   *
   * @return the resource description, never {@code null}
   */
  private IResourceDescription newSource() {
    IEObjectDescription baseObject = guarded(IEObjectDescription.class, EObjectDescription.create(BASE_NAME, base, baseUserData));
    IEObjectDescription derivedObject = guarded(IEObjectDescription.class, EObjectDescription.create(DERIVED_NAME, derived));
    IReferenceDescription reference = guarded(IReferenceDescription.class, new DefaultReferenceDescription(derived, base, EcorePackage.Literals.ECLASS__ESUPER_TYPES, INDEX_IN_LIST, PACKAGE_URI));
    Iterable<QualifiedName> importedNames = () -> {
      checkLoaded("imported names");
      return IMPORTED_NAMES.iterator();
    };
    return guarded(IResourceDescription.class, new TestResourceDescription(RESOURCE_URI, List.of(baseObject, derivedObject), List.of(reference), importedNames));
  }

  /**
   * Fails if the test resource is unloaded.
   *
   * @param read
   *          what is read from the source, must not be {@code null}
   */
  private void checkLoaded(final String read) {
    if (!resource.isLoaded()) {
      throw new IllegalStateException("The source is read after its resource was unloaded: " + read);
    }
  }

  /**
   * Wraps a description so that every call on it fails once the test resource is unloaded.
   *
   * @param <T>
   *          the type of the description
   * @param type
   *          the interface of the description, must not be {@code null}
   * @param description
   *          the description, must not be {@code null}
   * @return the wrapped description, never {@code null}
   */
  private <T> T guarded(final Class<T> type, final T description) {
    return type.cast(Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
      checkLoaded(method.getName());
      try {
        return method.invoke(description, args);
      } catch (InvocationTargetException e) {
        throw e.getCause();
      }
    }));
  }

  /**
   * A detachable object description whose name is an alias.
   */
  private static final class AliasedDetachableDescription extends DetachableEObjectDescription {

    private final QualifiedName alias;

    AliasedDetachableDescription(final QualifiedName alias, final QualifiedName qualifiedName, final EObject element) {
      super(qualifiedName, element, Map.of());
      this.alias = alias;
    }

    @Override
    public QualifiedName getName() {
      return alias;
    }
  }

  /**
   * A reference description which is not DDK's and fails when it is detached.
   */
  private static final class DetachableReference implements IReferenceDescription, IDetachableDescription<IReferenceDescription> {

    private final IReferenceDescription delegate;

    DetachableReference(final IReferenceDescription delegate) {
      this.delegate = delegate;
    }

    @Override
    public URI getSourceEObjectUri() {
      return delegate.getSourceEObjectUri();
    }

    @Override
    public URI getTargetEObjectUri() {
      return delegate.getTargetEObjectUri();
    }

    @Override
    public int getIndexInList() {
      return delegate.getIndexInList();
    }

    @Override
    public EReference getEReference() {
      return delegate.getEReference();
    }

    @Override
    public URI getContainerEObjectURI() {
      return delegate.getContainerEObjectURI();
    }

    @Override
    public IReferenceDescription detach() {
      throw new UnsupportedOperationException("The copier must not detach a reference description.");
    }
  }

  /**
   * A resource description with the given contents.
   */
  private static final class TestResourceDescription extends AbstractResourceDescription {

    private final URI uri;
    private final List<IEObjectDescription> exportedObjects;
    private final List<IReferenceDescription> referenceDescriptions;
    private final Iterable<QualifiedName> importedNames;

    TestResourceDescription(final URI uri, final List<IEObjectDescription> exportedObjects, final List<IReferenceDescription> referenceDescriptions, final Iterable<QualifiedName> importedNames) {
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
  }

}
