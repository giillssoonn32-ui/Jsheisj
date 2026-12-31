package com.example.core

import com.example.data.ShareSession
import java.net.URLEncoder

object WebPortalHtml {

    private fun escapeHtml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private fun commonCss(): String = """
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
          font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
          background: #0b0f17;
          color: #f1f5f9;
          min-height: 100vh;
          display: flex;
          justify-content: center;
          padding: 24px 16px 48px;
        }
        .shell { width: 100%; max-width: 560px; }
        .brand { display: flex; align-items: center; gap: 12px; margin-bottom: 22px; }
        .badge {
          width: 40px; height: 40px; border-radius: 12px;
          background: linear-gradient(135deg, #4f9cf9, #2dd4bf);
          display: flex; align-items: center; justify-content: center;
          font-weight: 800; color: #061428; font-size: 18px;
        }
        .brand h1 { font-size: 20px; font-weight: 700; letter-spacing: -0.3px; }
        .brand p { font-size: 12px; color: #94a3b8; }
        .card {
          background: #121826;
          border: 1px solid #243047;
          border-radius: 20px;
          padding: 20px;
          margin-bottom: 16px;
        }
        .meta { display: flex; flex-wrap: wrap; gap: 8px; margin: 12px 0 18px; }
        .chip {
          background: #182032; color: #cbd5e1; border: 1px solid #2a3750;
          padding: 5px 10px; border-radius: 999px; font-size: 12px;
        }
        .chip.teal { color: #2dd4bf; border-color: #164e4b; background: #0e2e2d; }
        .file {
          display: flex; align-items: center; justify-content: space-between;
          gap: 12px; background: #182032; border: 1px solid #233046;
          border-radius: 14px; padding: 12px 14px; margin-bottom: 10px;
        }
        .file-info { min-width: 0; flex: 1; }
        .file-name {
          font-size: 14px; font-weight: 600; color: #f8fafc;
          white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
        }
        .file-sub { font-size: 12px; color: #94a3b8; margin-top: 2px; }
        .btn {
          display: inline-flex; align-items: center; justify-content: center;
          background: #4f9cf9; color: #04152d; font-weight: 700; font-size: 13px;
          text-decoration: none; border: none; border-radius: 12px;
          padding: 10px 16px; cursor: pointer; white-space: nowrap;
        }
        .btn:active { opacity: 0.85; }
        .btn-full { width: 100%; padding: 14px; font-size: 15px; }
        input[type="password"], input[type="text"] {
          width: 100%; padding: 12px 14px; border-radius: 12px;
          border: 1px solid #30415e; background: #0f1522; color: #f1f5f9;
          font-size: 18px; letter-spacing: 6px; text-align: center; margin: 12px 0;
        }
        .dropzone {
          border: 2px dashed #32507a; background: #0f1626;
          border-radius: 16px; padding: 28px 16px; text-align: center;
          cursor: pointer; margin: 14px 0;
        }
        .progress-track {
          height: 8px; background: #1f2a40; border-radius: 999px;
          overflow: hidden; margin-top: 10px;
        }
        .progress-bar {
          height: 100%; width: 0%;
          background: linear-gradient(90deg, #4f9cf9, #2dd4bf);
          transition: width 0.15s ease;
        }
        .note { font-size: 12px; color: #64748b; text-align: center; margin-top: 16px; line-height: 1.5; }
        .err { color: #f87171; font-size: 13px; margin-bottom: 10px; }
        .ok { color: #2dd4bf; font-size: 13px; margin-top: 10px; }
    """.trimIndent()

    fun pinPromptPage(deviceName: String, token: String, wrongPin: Boolean): String {
        val errHtml = if (wrongPin) {
            """<p class="err">PIN incorreto. Tente novamente.</p>"""
        } else {
            ""
        }
        return """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>VeloShare • Proteção por PIN</title>
              <style>${commonCss()}</style>
            </head>
            <body>
              <div class="shell">
                <div class="brand">
                  <div class="badge">V</div>
                  <div><h1>VeloShare</h1><p>De ${escapeHtml(deviceName)}</p></div>
                </div>
                <div class="card">
                  <h2 style="font-size:18px;margin-bottom:6px;">Sessão protegida</h2>
                  <p style="font-size:13px;color:#94a3b8;">Digite o PIN de 4 dígitos exibido no dispositivo Android para liberar os arquivos.</p>
                  $errHtml
                  <form method="GET" action="/s/$token">
                    <input name="pin" type="password" inputmode="numeric" maxlength="6" placeholder="••••" autofocus required />
                    <button class="btn btn-full" type="submit">Desbloquear arquivos</button>
                  </form>
                </div>
                <p class="note">Transferência direta pela rede local sem perda de qualidade.</p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun downloadPortalPage(deviceName: String, session: ShareSession, pinQuery: String?): String {
        val remaining = FormatUtils.formatCountdown(session.expiresAtMs - System.currentTimeMillis())
        val pinParam = if (!pinQuery.isNullOrBlank()) "?pin=${URLEncoder.encode(pinQuery, "UTF-8")}" else ""
        val filesHtml = session.files.mapIndexed { idx, file ->
            val hashBadge = file.sha256Prefix?.let { " • SHA-256 ${escapeHtml(it)}" } ?: ""
            """
            <div class="file">
              <div class="file-info">
                <div class="file-name">${escapeHtml(file.displayName)}</div>
                <div class="file-sub">${FormatUtils.formatBytes(file.sizeBytes)}$hashBadge</div>
              </div>
              <a class="btn" href="/s/${session.token}/file/$idx$pinParam" download="${escapeHtml(file.displayName)}">Baixar</a>
            </div>
            """.trimIndent()
        }.joinToString("\n")

        return """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>VeloShare • ${session.files.size} arquivo(s)</title>
              <style>${commonCss()}</style>
            </head>
            <body>
              <div class="shell">
                <div class="brand">
                  <div class="badge">V</div>
                  <div><h1>VeloShare</h1><p>Enviado por ${escapeHtml(deviceName)}</p></div>
                </div>
                <div class="card">
                  <h2 style="font-size:18px;">Qualidade original disponível</h2>
                  <div class="meta">
                    <span class="chip teal">Sem compressão</span>
                    <span class="chip">${session.files.size} item(ns)</span>
                    <span class="chip">${FormatUtils.formatBytes(session.totalBytes)}</span>
                    <span class="chip">Expira em $remaining</span>
                  </div>
                  $filesHtml
                </div>
                <p class="note">Compatível com iPhone, iPad, macOS, Windows, Chromebook e Android.<br/>Os arquivos trafegam diretamente pela sua rede Wi-Fi.</p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun uploadPortalPage(deviceName: String, token: String, pinRequired: Boolean): String {
        val pinInput = if (pinRequired) {
            """
            <label style="font-size:12px;color:#94a3b8;display:block;margin-top:8px;">PIN exibido no Android</label>
            <input id="pin" type="password" inputmode="numeric" maxlength="6" placeholder="••••" />
            """.trimIndent()
        } else {
            ""
        }
        return """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>VeloShare • Enviar para ${escapeHtml(deviceName)}</title>
              <style>${commonCss()}</style>
            </head>
            <body>
              <div class="shell">
                <div class="brand">
                  <div class="badge">V</div>
                  <div><h1>VeloShare</h1><p>Enviar para ${escapeHtml(deviceName)}</p></div>
                </div>
                <div class="card">
                  <h2 style="font-size:18px;">Enviar arquivos pelo navegador</h2>
                  <p style="font-size:13px;color:#94a3b8;margin-top:6px;">
                    Envie fotos, vídeos em qualidade original, áudios ou documentos do iPhone, iPad, Mac ou PC diretamente para este Android.
                  </p>
                  $pinInput
                  <label class="dropzone" for="picker" style="display:block;">
                    <div style="font-size:15px;font-weight:600;color:#4f9cf9;">Toque para selecionar arquivos</div>
                    <div style="font-size:12px;color:#94a3b8;margin-top:4px;">Suporta múltiplos arquivos em qualidade original</div>
                  </label>
                  <label class="btn" for="folderPicker" style="display:block;text-align:center;margin-top:8px;background:#1e293b;color:#e2e8f0;border:1px solid #334155;cursor:pointer;">
                    Ou selecionar pasta inteira
                  </label>
                  <input id="picker" type="file" multiple style="display:none;" />
                  <input id="folderPicker" type="file" webkitdirectory multiple style="display:none;" />
                  <div id="list"></div>
                  <button id="sendBtn" class="btn btn-full" disabled onclick="uploadAll()">Enviar agora</button>
                  <div id="status" class="ok"></div>
                </div>
                <p class="note">Conexão local Wi-Fi direta • Sem instalar aplicativo • Limite de 10 GB/arquivo.</p>
              </div>
              <script>
                const picker = document.getElementById('picker');
                const folderPicker = document.getElementById('folderPicker');
                const list = document.getElementById('list');
                const sendBtn = document.getElementById('sendBtn');
                const statusEl = document.getElementById('status');
                let selected = [];

                picker.addEventListener('change', () => {
                  selected = Array.from(picker.files || []);
                  render();
                });

                folderPicker.addEventListener('change', () => {
                  selected = Array.from(folderPicker.files || []);
                  render();
                });

                function fmt(b) {
                  if (b < 1024) return b + ' B';
                  if (b < 1048576) return (b / 1024).toFixed(1) + ' KB';
                  if (b < 1073741824) return (b / 1048576).toFixed(1) + ' MB';
                  return (b / 1073741824).toFixed(2) + ' GB';
                }

                function render() {
                  list.innerHTML = '';
                  selected.forEach((f, i) => {
                    const row = document.createElement('div');
                    row.className = 'file';
                    row.style.flexDirection = 'column';
                    row.style.alignItems = 'stretch';
                    const nameEl = document.createElement('div');
                    nameEl.className = 'file-name';
                    nameEl.textContent = f.webkitRelativePath || f.name;
                    const subEl = document.createElement('div');
                    subEl.className = 'file-sub';
                    subEl.textContent = fmt(f.size);
                    const track = document.createElement('div');
                    track.className = 'progress-track';
                    const bar = document.createElement('div');
                    bar.className = 'progress-bar';
                    bar.id = 'pb_' + i;
                    track.appendChild(bar);
                    row.appendChild(nameEl);
                    row.appendChild(subEl);
                    row.appendChild(track);
                    list.appendChild(row);
                  });
                  sendBtn.disabled = selected.length === 0;
                  statusEl.textContent = '';
                }

                async function uploadAll() {
                  sendBtn.disabled = true;
                  const pinEl = document.getElementById('pin');
                  const pin = pinEl ? pinEl.value.trim() : '';
                  let okCount = 0;
                  for (let i = 0; i < selected.length; i++) {
                    const f = selected[i];
                    statusEl.textContent = 'Enviando ' + (i + 1) + ' de ' + selected.length + '…';
                    const ok = await sendOne(f, i, pin);
                    if (ok) okCount++;
                  }
                  statusEl.textContent = okCount + ' de ' + selected.length + ' arquivo(s) enviados com sucesso!';
                  sendBtn.disabled = false;
                }

                function sendOne(file, idx, pin) {
                  return new Promise((resolve) => {
                    const xhr = new XMLHttpRequest();
                    xhr.open('POST', '/receive/$token/upload', true);
                    xhr.setRequestHeader('X-File-Name', encodeURIComponent(file.name));
                    xhr.setRequestHeader('X-Mime-Type', file.type || 'application/octet-stream');
                    xhr.setRequestHeader('X-File-Size', String(file.size));
                    if (pin) xhr.setRequestHeader('X-Pin', pin);
                    xhr.upload.onprogress = (e) => {
                      if (e.lengthComputable) {
                        const pct = Math.round((e.loaded / e.total) * 100);
                        const pb = document.getElementById('pb_' + idx);
                        if (pb) pb.style.width = pct + '%';
                      }
                    };
                    xhr.onload = () => {
                      if (xhr.status >= 200 && xhr.status < 300) {
                        const pb = document.getElementById('pb_' + idx);
                        if (pb) pb.style.width = '100%';
                        resolve(true);
                      } else {
                        statusEl.textContent = 'Erro (' + xhr.status + '): verifique o PIN.';
                        resolve(false);
                      }
                    };
                    xhr.onerror = () => resolve(false);
                    xhr.send(file);
                  });
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    fun installApkPortalPage(
        deviceName: String,
        token: String,
        apkSizeBytes: Long,
        sha256Prefix: String,
        expiresAtMs: Long,
        pinRequired: Boolean
    ): String {
        val remaining = FormatUtils.formatCountdown(expiresAtMs - System.currentTimeMillis())
        val pinHtml = if (pinRequired) {
            """
            <p style="font-size:13px;color:#94a3b8;margin-top:8px;">Digite o PIN de 4 dígitos exibido no celular principal:</p>
            <form method="GET" action="/install/$token/VeloShare.apk">
              <input name="pin" type="password" inputmode="numeric" maxlength="6" placeholder="••••" required />
              <button class="btn btn-full" type="submit">Baixar VeloShare.apk</button>
            </form>
            """.trimIndent()
        } else {
            """<a class="btn btn-full" href="/install/$token/VeloShare.apk" download="VeloShare.apk">Baixar VeloShare.apk</a>"""
        }
        return """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>Instalar VeloShare • de ${escapeHtml(deviceName)}</title>
              <style>${commonCss()}</style>
            </head>
            <body>
              <div class="shell">
                <div class="brand">
                  <div class="badge">V</div>
                  <div><h1>VeloShare</h1><p>Enviado por ${escapeHtml(deviceName)}</p></div>
                </div>
                <div class="card">
                  <h2 style="font-size:20px;margin-bottom:6px;">Instalar aplicativo</h2>
                  <p style="font-size:13px;color:#94a3b8;">Baixe o instalador oficial diretamente pela rede local em alta velocidade (sem USB e sem internet).</p>
                  <div class="meta">
                    <span class="chip teal">APK Verificado</span>
                    <span class="chip">${FormatUtils.formatBytes(apkSizeBytes)}</span>
                    <span class="chip">SHA-256 ${escapeHtml(sha256Prefix)}</span>
                    <span class="chip">Expira em $remaining</span>
                  </div>
                  $pinHtml
                  <div style="margin-top:16px;padding:12px;border-radius:12px;background:#182032;font-size:12px;color:#cbd5e1;line-height:1.6;">
                    <strong>Como concluir no Android:</strong><br/>
                    1. Toque no arquivo baixado <em>VeloShare.apk</em>.<br/>
                    2. Se solicitado, permita <em>Instalar desta fonte</em>.<br/>
                    3. Toque em <strong>Instalar</strong> e abra o VeloShare para parear com PIN.
                  </div>
                </div>
                <p class="note">Transferência segura direto do dispositivo ${escapeHtml(deviceName)}.</p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun homePage(
        deviceName: String,
        apkToken: String?,
        apkSizeBytes: Long,
        receiveToken: String?
    ): String {
        val apkBtn = if (!apkToken.isNullOrBlank()) {
            """<a class="btn btn-full" style="margin-bottom:10px;" href="/install/$apkToken">Baixar e instalar VeloShare (${FormatUtils.formatBytes(apkSizeBytes)})</a>"""
        } else ""
        val receiveBtn = if (!receiveToken.isNullOrBlank()) {
            """<a class="btn btn-full" style="background:#1e293b;color:#f1f5f9;border:1px solid #334155;" href="/receive/$receiveToken">Enviar arquivos sem instalar app</a>"""
        } else ""
        val bodyText = if (apkBtn.isBlank() && receiveBtn.isBlank()) {
            """<p style="font-size:13px;color:#94a3b8;">Servidor VeloShare ativo. Abra o app no celular principal e toque em <strong>Convite</strong> ou <strong>Link e QR</strong> para gerar uma sessão.</p>"""
        } else {
            """<p style="font-size:13px;color:#94a3b8;margin-bottom:16px;">Escolha como conectar com ${escapeHtml(deviceName)} pela mesma rede Wi-Fi:</p>$apkBtn$receiveBtn"""
        }
        return """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>VeloShare • ${escapeHtml(deviceName)}</title>
              <style>${commonCss()}</style>
            </head>
            <body>
              <div class="shell">
                <div class="brand">
                  <div class="badge">V</div>
                  <div><h1>VeloShare</h1><p>${escapeHtml(deviceName)} • Rede local Wi-Fi</p></div>
                </div>
                <div class="card">
                  <h2 style="font-size:18px;margin-bottom:8px;">Conectado ao VeloShare</h2>
                  $bodyText
                </div>
                <p class="note">Conexão direta sem internet • Transferência em qualidade original.</p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun expiredPage(): String = """
        <!doctype html>
        <html lang="pt-BR">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>VeloShare • Sessão expirada</title>
          <style>${commonCss()}</style>
        </head>
        <body>
          <div class="shell">
            <div class="card" style="text-align:center;padding:36px 20px;">
              <h2 style="margin-bottom:8px;">Link expirado ou encerrado</h2>
              <p style="font-size:14px;color:#94a3b8;">Gere um novo QR Code ou link temporário no aplicativo VeloShare.</p>
            </div>
          </div>
        </body>
        </html>
    """.trimIndent()
}
