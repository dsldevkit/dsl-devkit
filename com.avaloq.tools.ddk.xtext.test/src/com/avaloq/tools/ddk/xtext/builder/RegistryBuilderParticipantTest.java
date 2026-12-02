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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IExtensionPoint;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.xtext.Grammar;
import org.eclipse.xtext.IGrammarAccess;
import org.eclipse.xtext.builder.IXtextBuilderParticipant;
import org.eclipse.xtext.builder.IXtextBuilderParticipant.BuildType;
import org.eclipse.xtext.builder.IXtextBuilderParticipant.IBuildContext;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.resource.IResourceServiceProvider;
import org.eclipse.xtext.service.OperationCanceledError;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.resource.ResourceServiceProviderLocator;
import com.google.inject.Guice;
import com.google.inject.Injector;


/**
 * Tests for {@link RegistryBuilderParticipant}.
 */
@SuppressWarnings({"restriction", "nls"})
public class RegistryBuilderParticipantTest {

  private static final String FILE_EXTENSION = "registrybuilderparticipanttest";
  private static final String LANGUAGE_ID = "com.avaloq.tools.ddk.xtext.builder.RegistryBuilderParticipantTestLanguage";
  private static final String FIRST = "first";
  private static final String SECOND = "second";
  private static final String LANGUAGE = "language";
  private static final String CANCEL_MUST_REACH_BUILDER = "a participant's cancel must reach the builder";
  private static final String UNREPORTED_CANCEL_MUST_REACH_BUILDER = "a cancel no participant reported must still reach the builder";
  private static final String NOTHING_RUNS_AFTER_CANCEL = "no participant may run after the cancel";
  private static final URI DELTA_URI = URI.createURI("platform:/resource/project/a." + FILE_EXTENSION);

  private final IProgressMonitor monitor = new NullProgressMonitor();
  private final List<String> built = new ArrayList<>();

  @AfterEach
  public void unregisterLanguage() {
    IResourceServiceProvider.Registry.INSTANCE.getExtensionToFactoryMap().remove(FILE_EXTENSION);
  }

  @Test
  public void cancelInACommonParticipantCancelsTheBuild() {
    OperationCanceledException canceled = new OperationCanceledException();
    RegistryBuilderParticipant participant = participant(common(FIRST, () -> {
      throw canceled;
    }), common(SECOND, () -> {}));

    assertSame(canceled, assertThrows(OperationCanceledException.class, () -> participant.build(buildContext(), monitor)), CANCEL_MUST_REACH_BUILDER);
    assertEquals(List.of(FIRST), built, NOTHING_RUNS_AFTER_CANCEL);
  }

  @Test
  public void cancelErrorInACommonParticipantCancelsTheBuild() {
    OperationCanceledError canceled = new OperationCanceledError(new OperationCanceledException());
    RegistryBuilderParticipant participant = participant(common(FIRST, () -> {
      throw canceled;
    }), common(SECOND, () -> {}));

    assertSame(canceled, assertThrows(OperationCanceledError.class, () -> participant.build(buildContext(), monitor)), CANCEL_MUST_REACH_BUILDER);
    assertEquals(List.of(FIRST), built, NOTHING_RUNS_AFTER_CANCEL);
  }

  @Test
  public void cancelInALanguageSpecificParticipantCancelsTheBuild() {
    OperationCanceledException canceled = new OperationCanceledException();
    RegistryBuilderParticipant participant = participant(new LanguageSpecificParticipant(() -> {
      throw canceled;
    }), common("common", () -> {}));

    assertSame(canceled, assertThrows(OperationCanceledException.class, () -> participant.build(buildContext(), monitor)), CANCEL_MUST_REACH_BUILDER);
    assertEquals(List.of(LANGUAGE), built, NOTHING_RUNS_AFTER_CANCEL);
  }

  @Test
  public void cancelDuringTheLastParticipantCancelsTheBuild() {
    RegistryBuilderParticipant participant = participant(common("last", () -> monitor.setCanceled(true)));

    assertThrows(OperationCanceledException.class, () -> participant.build(buildContext(), monitor), UNREPORTED_CANCEL_MUST_REACH_BUILDER);
  }

  @Test
  public void cancelWithoutCommonParticipantsCancelsTheBuild() {
    RegistryBuilderParticipant participant = participant(new LanguageSpecificParticipant(() -> monitor.setCanceled(true)));

    assertThrows(OperationCanceledException.class, () -> participant.build(buildContext(), monitor), UNREPORTED_CANCEL_MUST_REACH_BUILDER);
  }

  @Test
  public void failingParticipantDoesNotStopTheOthers() {
    RegistryBuilderParticipant participant = participant(new LanguageSpecificParticipant(() -> {
      throw new IllegalStateException("language participant failed");
    }), common(FIRST, () -> {
      throw new IllegalStateException("first participant failed");
    }), common(SECOND, () -> {}));

    assertDoesNotThrow(() -> participant.build(buildContext(), monitor));
    assertEquals(List.of(LANGUAGE, FIRST, SECOND), built, "the build must go on after a participant failed");
  }

  /**
   * Creates a participant with the given participants registered, in the given order.
   *
   * @param participants
   *          the registered participants, must not be {@code null}
   * @return the participant, never {@code null}
   */
  private static RegistryBuilderParticipant participant(final IXtextBuilderParticipant... participants) {
    IConfigurationElement[] elements = new IConfigurationElement[participants.length];
    for (int i = 0; i < participants.length; i++) {
      elements[i] = mock(IConfigurationElement.class);
      when(elements[i].getName()).thenReturn("participant");
      when(elements[i].getAttribute("class")).thenReturn("participant" + i);
      when(elements[i].getChildren()).thenReturn(new IConfigurationElement[0]);
      try {
        when(elements[i].createExecutableExtension("class")).thenReturn(participants[i]);
      } catch (CoreException e) {
        throw new IllegalStateException(e);
      }
    }
    IExtensionPoint extensionPoint = mock(IExtensionPoint.class);
    when(extensionPoint.getConfigurationElements()).thenReturn(elements);
    IExtensionRegistry extensionRegistry = mock(IExtensionRegistry.class);
    when(extensionRegistry.getExtensionPoint("org.eclipse.xtext.builder", "participant")).thenReturn(extensionPoint);

    Grammar grammar = mock(Grammar.class);
    when(grammar.getName()).thenReturn(LANGUAGE_ID);
    IGrammarAccess grammarAccess = mock(IGrammarAccess.class);
    when(grammarAccess.getGrammar()).thenReturn(grammar);
    IResourceServiceProvider resourceServiceProvider = mock(IResourceServiceProvider.class);
    when(resourceServiceProvider.canHandle(DELTA_URI)).thenReturn(true);
    when(resourceServiceProvider.get(IGrammarAccess.class)).thenReturn(grammarAccess);
    when(resourceServiceProvider.get(Injector.class)).thenReturn(Guice.createInjector());
    IResourceServiceProvider.Registry.INSTANCE.getExtensionToFactoryMap().put(FILE_EXTENSION, resourceServiceProvider);
    ResourceServiceProviderLocator locator = mock(ResourceServiceProviderLocator.class);
    when(locator.getResourceServiceProviderById(LANGUAGE_ID)).thenReturn(resourceServiceProvider);

    RegistryBuilderParticipant participant = new RegistryBuilderParticipant();
    Guice.createInjector(binder -> {
      binder.bind(IExtensionRegistry.class).toInstance(extensionRegistry);
      binder.bind(ResourceServiceProviderLocator.class).toInstance(locator);
    }).injectMembers(participant);
    return participant;
  }

  private static IBuildContext buildContext() {
    IResourceDescription.Delta delta = mock(IResourceDescription.Delta.class);
    when(delta.getUri()).thenReturn(DELTA_URI);
    IBuildContext buildContext = mock(IBuildContext.class);
    when(buildContext.getDeltas()).thenReturn(List.of(delta));
    when(buildContext.getBuiltProject()).thenReturn(mock(IProject.class));
    when(buildContext.getResourceSet()).thenReturn(new ResourceSetImpl());
    when(buildContext.getBuildType()).thenReturn(BuildType.INCREMENTAL);
    return buildContext;
  }

  private IXtextBuilderParticipant common(final String name, final Runnable build) {
    return (buildContext, progress) -> {
      built.add(name);
      build.run();
    };
  }

  /**
   * A participant of the test language.
   */
  private final class LanguageSpecificParticipant implements ILanguageSpecificBuilderParticipant {

    private final Runnable action;

    LanguageSpecificParticipant(final Runnable action) {
      this.action = action;
    }

    @Override
    public String getLanguageId() {
      return LANGUAGE_ID;
    }

    @Override
    public void build(final IBuildContext buildContext, final IProgressMonitor progress) {
      built.add(LANGUAGE);
      action.run();
    }
  }

}
