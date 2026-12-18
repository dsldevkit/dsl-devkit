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
package com.avaloq.tools.ddk.xtext.resource.persistence;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.eclipse.xtext.resource.persistence.StorageAwareResource;


/** Uncompressed binary entries in one owned buffer. Only the builder reads the resource; only the worker creates a ZIP stream. */
final class ResourceStorageSnapshot {
  private static final int INITIAL_BUFFER_SIZE = 8192;
  private static final int EXPECTED_COMPRESSION_RATIO = 4;

  private record Entry(String name, int offset, int length) {
  }

  private static final class Buffer extends ByteArrayOutputStream {
    Buffer(final int initialSize) {
      super(initialSize);
    }

    void writeEntry(final ZipOutputStream zip, final Entry entry) throws IOException {
      zip.putNextEntry(new ZipEntry(entry.name()));
      zip.write(buf, entry.offset(), entry.length());
      zip.closeEntry();
    }

    ByteArrayInputStream inputStream() {
      return new ByteArrayInputStream(buf, 0, count);
    }
  }

  private final Buffer data = new Buffer(INITIAL_BUFFER_SIZE);
  private final List<Entry> entries = new ArrayList<>();

  ResourceStorageSnapshot(final DirectLinkingResourceStorageWritable writable, final StorageAwareResource resource) {
    BufferedOutputStream out = new BufferedOutputStream(data);
    writable.writeEntriesTo(resource, (name, writer) -> {
      int start = data.size();
      writer.write(out);
      out.flush();
      entries.add(new Entry(name, start, data.size() - start));
    });
  }

  ByteArrayInputStream toZipInputStream() {
    Buffer compressed = new Buffer(data.size() / EXPECTED_COMPRESSION_RATIO);
    try (ZipOutputStream zip = new ZipOutputStream(compressed)) {
      for (Entry entry : entries) {
        data.writeEntry(zip, entry);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return compressed.inputStream();
  }
}
