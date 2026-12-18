package com.example.domain

import com.example.data.local.TrackEntity

/**
 * Generates a self-contained, offline-capable HTML report of the user's music library
 * and tag completeness audit that opens cleanly in any browser.
 */
object HtmlReportExporter {

  fun buildHtmlReport(tracks: List<TrackEntity>, isPersian: Boolean): String {
    val dir = if (isPersian) "rtl" else "ltr"
    val lang = if (isPersian) "fa" else "en"
    val total = tracks.size
    val avg = if (total == 0) 0 else tracks.map { it.completenessScore }.average().toInt()
    val synced = tracks.count { it.syncStatus.name == "SYNCED" }
    val pending = tracks.count { it.pendingUpgradeCount > 0 }

    val rows =
      tracks.joinToString("\n") { t ->
        val scoreClass =
          when {
            t.completenessScore >= 90 -> "ok"
            t.completenessScore >= 60 -> "warn"
            else -> "bad"
          }
        """
        <tr>
          <td>${esc(t.localTitle.ifBlank { t.displayName })}</td>
          <td>${esc(t.localArtist.ifBlank { "—" })}</td>
          <td>${esc(t.localAlbum.ifBlank { "—" })}</td>
          <td class="mono">${esc(t.formatLabel)}</td>
          <td class="mono">${esc(t.tagFormat)}</td>
          <td class="mono">${esc(t.localYear.ifBlank { "—" })}</td>
          <td class="mono">${esc(t.localGenre.ifBlank { "—" })}</td>
          <td class="mono"><span class="pill $scoreClass">${t.completenessScore}%</span></td>
          <td class="mono">${esc(t.syncStatus.name)}</td>
        </tr>
        """.trimIndent()
      }

    val title = if (isPersian) "گزارش کتابخانه موسیقی TagSync" else "TagSync Music Library Report"
    val subtitle =
      if (isPersian) "$total قطعه • میانگین تکمیل: $avg% • همگام‌شده: $synced • آماده ارتقا: $pending"
      else "$total tracks • Avg completeness: $avg% • Synced: $synced • Upgrades ready: $pending"

    val headers =
      if (isPersian) {
        "<th>عنوان</th><th>هنرمند</th><th>آلبوم</th><th>فرمت</th><th>نوع تگ</th><th>سال</th><th>سبک</th><th>تکمیل</th><th>وضعیت</th>"
      } else {
        "<th>Title</th><th>Artist</th><th>Album</th><th>Format</th><th>Tag Spec</th><th>Year</th><th>Genre</th><th>Score</th><th>Status</th>"
      }

    return """
      <!doctype html>
      <html lang="$lang" dir="$dir">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width,initial-scale=1" />
        <title>$title</title>
        <style>
          body{margin:0;padding:24px;background:#0b0e17;color:#f1f5f9;font-family:system-ui,-apple-system,Segoe UI,Tahoma,sans-serif}
          .wrap{max-width:1180px;margin:0 auto}
          h1{margin:0 0 6px;font-size:24px;color:#2dd4bf}
          p{margin:0 0 18px;color:#94a3b8;font-size:14px}
          .card{background:#111625;border:1px solid #2b3554;border-radius:14px;overflow:auto}
          table{width:100%;border-collapse:collapse;font-size:13px}
          th,td{padding:10px 12px;border-bottom:1px solid #1e2640;text-align:start}
          th{background:#171d30;color:#94a3b8;font-weight:600;position:sticky;top:0}
          .mono{font-family:ui-monospace,SFMono-Regular,Consolas,monospace;font-size:12px}
          .pill{display:inline-block;padding:2px 8px;border-radius:999px;font-weight:600}
          .ok{background:#064e3b;color:#34d399}
          .warn{background:#451a03;color:#fbbf24}
          .bad{background:#4c0519;color:#fb7185}
        </style>
      </head>
      <body>
        <div class="wrap">
          <h1>$title</h1>
          <p>$subtitle</p>
          <div class="card">
            <table>
              <thead><tr>$headers</tr></thead>
              <tbody>$rows</tbody>
            </table>
          </div>
        </div>
      </body>
      </html>
    """.trimIndent()
  }

  private fun esc(s: String): String =
    s.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
}
