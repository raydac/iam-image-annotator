package com.igormaznitsa.annotator.api.png;

import java.nio.ByteBuffer;

public final class PngConstants {

  public static final byte[] SIGNATURE = pngFileHeader();

  /**
   * Ancillary chunk: UTF-8 JSON annotations.
   */
  public static final String CHUNK_IANN = "iANN";

  /**
   * Ancillary chunk: original base image as a complete PNG byte sequence.
   */
  public static final String CHUNK_IBSE = "iBSE";

  private PngConstants() {
  }

  public static boolean isIannChunk(final String type) {
    return CHUNK_IANN.equals(type);
  }

  public static boolean isIbseChunk(final String type) {
    return CHUNK_IBSE.equals(type);
  }

  public static boolean isCustomChunk(final String type) {
    return isIannChunk(type) || isIbseChunk(type);
  }

  private static byte[] pngFileHeader() {
    return ByteBuffer.allocate(Long.BYTES).putLong(PngChunkType.SIGNATURE_LONG).array();
  }
}
