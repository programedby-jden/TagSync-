package com.example.data.tags

import java.nio.charset.StandardCharsets

enum class AudioContainerFormat(val displayName: String, val tagSpecName: String, val supportsDirectWrite: Boolean) {
  MP3("MP3", "ID3v2.3", true),
  FLAC("FLAC", "FLAC Vorbis", true),
  MP4("M4A / MP4", "MP4 iTunes", true),
  WAV("WAV", "RIFF INFO + ID3v2", true),
  AIFF("AIFF", "AIFF ID3v2", true),
  OGG_VORBIS("OGG Vorbis", "Vorbis Comment", true),
  OGG_OPUS("Opus", "OpusTags", true),
  OGG_SPEEX("Speex", "Speex Comment", true),
  DSF("DSF (DSD)", "DSF ID3v2", true),
  APE_FAMILY("APE / WV / MPC", "APEv2", true),
  AAC_ADTS("AAC", "ID3v2 + ADTS", true),
  GENERIC_ID3("Audio (ID3)", "ID3v2.3", true),
  GENERIC_APEV2("Audio (APEv2)", "APEv2", true),
  UNKNOWN_MEDIA("Audio", "MediaStore + Sidecar", false),
}

object AudioFormatDetector {

  val KNOWN_AUDIO_EXTENSIONS =
    setOf(
      "mp3", "mp2", "mp1", "flac", "fla",
      "m4a", "m4b", "m4p", "m4r", "mp4", "alac", "aac", "3gp", "3ga",
      "wav", "wave", "bwf", "rf64",
      "aif", "aiff", "aifc",
      "ogg", "oga", "ogx", "opus", "spx",
      "ape", "mac", "wv", "wvc", "mpc", "mp+", "mpp", "tta", "ofr", "ofs", "tak", "shn",
      "dsf", "dff", "wma", "asf", "amr", "awb", "mka", "weba", "webm", "caf", "ac3", "eac3",
      "dts", "ra", "rm", "mid", "midi", "mod", "xm", "it", "s3m", "vox", "au", "snd",
    )

  /**
   * Detects audio container format using magic bytes first (reliable even for misnamed
   * or unfamiliar extensions), falling back to MIME type and extension.
   */
  fun detect(
    header: ByteArray,
    fileName: String,
    mimeType: String,
  ): AudioContainerFormat {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    val mime = mimeType.lowercase()

    if (header.size >= 4) {
      val s4 = String(header, 0, 4, StandardCharsets.ISO_8859_1)
      when {
        s4 == "fLaC" -> return AudioContainerFormat.FLAC
        s4 == "RIFF" && header.size >= 12 &&
          String(header, 8, 4, StandardCharsets.ISO_8859_1) == "WAVE" -> return AudioContainerFormat.WAV
        s4 == "RF64" && header.size >= 12 &&
          String(header, 8, 4, StandardCharsets.ISO_8859_1) == "WAVE" -> return AudioContainerFormat.WAV
        s4 == "FORM" && header.size >= 12 -> {
          val formType = String(header, 8, 4, StandardCharsets.ISO_8859_1)
          if (formType == "AIFF" || formType == "AIFC") return AudioContainerFormat.AIFF
        }
        s4 == "DSD " -> return AudioContainerFormat.DSF
        s4 == "OggS" -> {
          return detectOggCodec(header, ext, mime)
        }
        s4 == "MAC " -> return AudioContainerFormat.APE_FAMILY
        s4 == "wvpk" -> return AudioContainerFormat.APE_FAMILY
        s4 == "MPCK" || s4.startsWith("MP+") -> return AudioContainerFormat.APE_FAMILY
        s4 == "TTA1" -> return AudioContainerFormat.GENERIC_ID3
        header.size >= 8 && String(header, 4, 4, StandardCharsets.ISO_8859_1) == "ftyp" ->
          return AudioContainerFormat.MP4
      }
      // ID3v2 header prefix can appear on MP3, MP2, AAC, TTA, or other streams
      if (header[0] == 'I'.code.toByte() &&
        header[1] == 'D'.code.toByte() &&
        header[2] == '3'.code.toByte()
      ) {
        return when (ext) {
          "aac" -> AudioContainerFormat.AAC_ADTS
          "mp3", "mp2", "mp1", "" -> AudioContainerFormat.MP3
          "tta" -> AudioContainerFormat.GENERIC_ID3
          else -> AudioContainerFormat.MP3
        }
      }
      // MPEG Audio Frame sync (MP3 / MP2 / MP1) or AAC ADTS sync
      if ((header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0) {
        val layer = (header[1].toInt() ushr 1) and 0x03
        return if (layer == 0 || ext == "aac") AudioContainerFormat.AAC_ADTS
        else AudioContainerFormat.MP3
      }
    }

    // Extension / MIME fallback
    return when {
      ext in setOf("mp3", "mp2", "mp1") || mime.contains("mpeg") || mime.contains("mp3") ->
        AudioContainerFormat.MP3
      ext in setOf("flac", "fla") || mime.contains("flac") -> AudioContainerFormat.FLAC
      ext in setOf("m4a", "m4b", "m4p", "m4r", "mp4", "alac") ||
        mime.contains("mp4") || mime.contains("m4a") || mime.contains("alac") ->
        AudioContainerFormat.MP4
      ext in setOf("wav", "wave", "bwf", "rf64") || mime.contains("wav") || mime.contains("wave") ->
        AudioContainerFormat.WAV
      ext in setOf("aif", "aiff", "aifc") || mime.contains("aiff") -> AudioContainerFormat.AIFF
      ext == "opus" || mime.contains("opus") -> AudioContainerFormat.OGG_OPUS
      ext == "spx" || mime.contains("speex") -> AudioContainerFormat.OGG_SPEEX
      ext in setOf("ogg", "oga", "ogx") || mime.contains("ogg") || mime.contains("vorbis") ->
        AudioContainerFormat.OGG_VORBIS
      ext == "dsf" -> AudioContainerFormat.DSF
      ext in setOf("ape", "mac", "wv", "wvc", "mpc", "mp+", "mpp", "ofr", "ofs", "tak", "shn") ->
        AudioContainerFormat.APE_FAMILY
      ext == "aac" || mime.contains("aac") -> AudioContainerFormat.AAC_ADTS
      ext == "tta" -> AudioContainerFormat.GENERIC_ID3
      ext in setOf("wma", "asf", "amr", "awb", "mka", "weba", "webm", "caf", "dff", "ac3", "eac3", "dts") ->
        AudioContainerFormat.GENERIC_APEV2
      else -> AudioContainerFormat.GENERIC_APEV2
    }
  }

  private fun detectOggCodec(header: ByteArray, ext: String, mime: String): AudioContainerFormat {
    val ascii = String(header, 0, minOf(header.size, 96), StandardCharsets.ISO_8859_1)
    return when {
      ascii.contains("OpusHead") || ext == "opus" || mime.contains("opus") ->
        AudioContainerFormat.OGG_OPUS
      ascii.contains("Speex   ") || ext == "spx" || mime.contains("speex") ->
        AudioContainerFormat.OGG_SPEEX
      else -> AudioContainerFormat.OGG_VORBIS
    }
  }
}
