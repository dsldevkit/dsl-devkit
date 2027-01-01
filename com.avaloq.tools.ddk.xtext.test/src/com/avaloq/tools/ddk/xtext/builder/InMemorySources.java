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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.impl.URIHandlerImpl;


/**
 * Sources kept in memory under {@code platform:/resource/<project>/}, served to resource sets as a URI handler so that no workspace is read or written.
 */
public final class InMemorySources extends URIHandlerImpl {

  /**
   * The kind of thread which reads a source.
   */
  public enum Reader {
    /** A thread of a resource loader in the indexing phase of a build. */
    INDEXING_LOADER,
    /** A thread of a resource loader in the linking phase of a build. */
    LINKING_LOADER,
    /** Any other thread, such as the thread of the build. */
    OTHER
  }

  private final String project;
  private final Supplier<Reader> currentReader;
  private final Map<URI, String> contents = new ConcurrentHashMap<>();
  private final Map<Reader, Map<URI, Set<Thread>>> readers = new EnumMap<>(Reader.class);

  /**
   * Creates an empty store.
   *
   * @param project
   *          the first segment of the URIs of all sources, must not be {@code null}
   * @param currentReader
   *          tells what kind of reader the calling thread is, must not be {@code null}
   */
  public InMemorySources(final String project, final Supplier<Reader> currentReader) {
    this.project = project;
    this.currentReader = currentReader;
    for (Reader reader : Reader.values()) {
      readers.put(reader, new ConcurrentHashMap<>());
    }
  }

  public String getProject() {
    return project;
  }

  /**
   * Returns the URIs of the sources which exist.
   *
   * @return a copy of the URIs, never {@code null}
   */
  public Set<URI> getUris() {
    return Set.copyOf(contents.keySet());
  }

  /**
   * Returns the URI of the source with the given file name, whether it exists or not.
   *
   * @param fileName
   *          the file name, must not be {@code null}
   * @return the URI, never {@code null}
   */
  public URI uri(final String fileName) {
    return URI.createPlatformResourceURI(project + '/' + fileName, true);
  }

  /**
   * Creates or replaces a source.
   *
   * @param fileName
   *          the file name, must not be {@code null}
   * @param content
   *          the new content, must not be {@code null}
   * @return the URI of the source, never {@code null}
   */
  public URI write(final String fileName, final String content) {
    URI uri = uri(fileName);
    contents.put(uri, content);
    return uri;
  }

  /**
   * Deletes a source.
   *
   * @param uri
   *          the URI of the source, must not be {@code null}
   */
  public void delete(final URI uri) {
    contents.remove(uri);
  }

  /**
   * Returns the threads of the given kind which have read the given source.
   *
   * @param uri
   *          the URI of the source, must not be {@code null}
   * @param reader
   *          the kind of the threads, must not be {@code null}
   * @return a copy of the threads, never {@code null}
   */
  public Set<Thread> getReaders(final URI uri, final Reader reader) {
    return Set.copyOf(readers.get(reader).getOrDefault(uri, Set.of()));
  }

  @Override
  public boolean canHandle(final URI uri) {
    return uri.isPlatformResource() && project.equals(uri.segment(1));
  }

  @Override
  public InputStream createInputStream(final URI uri, final Map<?, ?> options) throws IOException {
    String content = contents.get(uri);
    if (content == null) {
      throw new FileNotFoundException(uri.toString());
    }
    readers.get(currentReader.get()).computeIfAbsent(uri, key -> ConcurrentHashMap.newKeySet()).add(Thread.currentThread());
    return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
  }

  @Override
  public OutputStream createOutputStream(final URI uri, final Map<?, ?> options) {
    return new ByteArrayOutputStream() {
      @Override
      public void close() {
        contents.put(uri, toString(StandardCharsets.UTF_8));
      }
    };
  }

  @Override
  public void delete(final URI uri, final Map<?, ?> options) {
    contents.remove(uri);
  }

  @Override
  public boolean exists(final URI uri, final Map<?, ?> options) {
    return contents.containsKey(uri);
  }

}
