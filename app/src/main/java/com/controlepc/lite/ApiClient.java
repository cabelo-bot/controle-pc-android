package com.controlepc.lite;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.atomic.AtomicBoolean;

public class ApiClient {
    private final SharedPreferences prefs;

    public interface TransferListener {
        void onProgress(long bytesDone, long totalBytes);
        void onComplete(boolean ok, String mensagem);
    }

    public ApiClient(Context ctx) {
        this.prefs = ctx.getSharedPreferences("controlepc", Context.MODE_PRIVATE);
    }

    public String getEndereco() {
        return prefs.getString("endereco", "");
    }

    public String getToken() {
        return prefs.getString("token", "");
    }

    public String getMac() {
        return prefs.getString("mac", "");
    }

    public int getIntervaloMs() {
        return prefs.getInt("intervalo_ms", 3000);
    }

    public void salvarConfig(String endereco, String token, String mac, int intervaloMs) {
        prefs.edit()
                .putString("endereco", endereco.trim())
                .putString("token", token.trim())
                .putString("mac", mac.trim())
                .putInt("intervalo_ms", intervaloMs)
                .apply();
    }

    public String baseUrl() {
        String e = getEndereco().trim();
        if (e.isEmpty()) return "";
        if (!e.startsWith("http://") && !e.startsWith("https://")) {
            e = "http://" + e;
        }
        while (e.endsWith("/")) {
            e = e.substring(0, e.length() - 1);
        }
        return e;
    }

    public JSONObject request(String metodo, String rota, JSONObject body, int readTimeoutMs) throws Exception {
        String base = baseUrl();
        if (base.isEmpty()) {
            throw new IOException("Informe o endereco do PC em Configuracoes");
        }
        String url = base + (rota.startsWith("/") ? rota : "/" + rota);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(4500);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestMethod(metodo);
        c.setRequestProperty("X-Token", getToken());
        if ("POST".equals(metodo)) {
            c.setDoOutput(true);
            byte[] payload = body != null ? body.toString().getBytes("UTF-8") : new byte[0];
            if (body != null) {
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            }
            c.setFixedLengthStreamingMode(payload.length);
            OutputStream os = c.getOutputStream();
            if (payload.length > 0) os.write(payload);
            os.close();
        }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String texto = "";
        if (in != null) {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String linha;
            while ((linha = br.readLine()) != null) sb.append(linha);
            br.close();
            texto = sb.toString();
        }
        c.disconnect();
        JSONObject json;
        try {
            json = new JSONObject(texto);
        } catch (Exception e) {
            json = new JSONObject();
            json.put("ok", code < 400);
            json.put("mensagem", texto.isEmpty() ? ("HTTP " + code) : texto);
        }
        if (code >= 400) {
            json.put("ok", false);
        }
        return json;
    }

    // ---------- Wake-on-LAN ----------
    public String enviarWol(String macTexto, String enderecoTexto) throws Exception {
        byte[] mac = lerMac(macTexto);
        if (mac == null) {
            throw new IllegalArgumentException("MAC invalido. Use o formato AA:BB:CC:DD:EE:FF");
        }
        String ip = extrairIp(enderecoTexto);
        byte[] pacote = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) pacote[i] = (byte) 0xFF;
        for (int i = 0; i < 16; i++) System.arraycopy(mac, 0, pacote, 6 + i * 6, 6);

        DatagramSocket socket = new DatagramSocket();
        socket.setBroadcast(true);
        String[] destinos = {"255.255.255.255", broadcastDe(ip)};
        int[] portas = {9, 7};
        for (String d : destinos) {
            if (d == null) continue;
            for (int p : portas) {
                socket.send(new DatagramPacket(pacote, pacote.length, InetAddress.getByName(d), p));
            }
        }
        socket.close();
        return "Pacote Wake-on-LAN enviado. O PC deve ligar em instantes.";
    }

    private byte[] lerMac(String s) {
        if (s == null) return null;
        String[] partes = s.trim().split("[:\\-]");
        if (partes.length != 6) return null;
        byte[] r = new byte[6];
        try {
            for (int i = 0; i < 6; i++) r[i] = (byte) Integer.parseInt(partes[i], 16);
        } catch (NumberFormatException e) {
            return null;
        }
        return r;
    }

    private String extrairIp(String e) {
        if (e == null) return "";
        String limpo = e.trim().replace("http://", "").replace("https://", "");
        int i = limpo.indexOf(':');
        if (i >= 0) limpo = limpo.substring(0, i);
        int b = limpo.indexOf('/');
        if (b >= 0) limpo = limpo.substring(0, b);
        return limpo;
    }

    private String broadcastDe(String ip) {
        String[] o = ip.split("\\.");
        if (o.length != 4) return null;
        return o[0] + "." + o[1] + "." + o[2] + ".255";
    }

    // ---------- Upload streaming (suporta ate 4 GB) ----------
    public void uploadArquivo(Context ctx, Uri uri, String nome, long tamanho,
                              String pastaDestino, AtomicBoolean cancelar, TransferListener cb) {
        HttpURLConnection conn = null;
        try {
            String base = baseUrl();
            if (base.isEmpty()) {
                cb.onComplete(false, "Configure o endereco do PC primeiro");
                return;
            }
            if (tamanho < 0) {
                cb.onComplete(false, "Nao foi possivel determinar o tamanho do arquivo selecionado");
                return;
            }
            String urlStr = base + "/api/arquivos/enviar?raiz=downloads&pasta="
                    + URLEncoder.encode(pastaDestino == null ? "" : pastaDestino, "UTF-8")
                    + "&nome=" + URLEncoder.encode(nome, "UTF-8");

            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("X-Token", getToken());
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(tamanho);

            byte[] buf = new byte[65536];
            long enviados = 0;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                 OutputStream out = conn.getOutputStream()) {
                if (in == null) {
                    cb.onComplete(false, "Nao foi possivel abrir o arquivo no celular");
                    return;
                }
                int n;
                long ultimoCb = 0;
                while ((n = in.read(buf)) != -1) {
                    if (cancelar.get()) {
                        conn.disconnect();
                        cb.onComplete(false, "Envio cancelado");
                        return;
                    }
                    out.write(buf, 0, n);
                    enviados += n;
                    long agora = System.currentTimeMillis();
                    if (agora - ultimoCb > 120 || enviados == tamanho) {
                        ultimoCb = agora;
                        cb.onProgress(enviados, tamanho);
                    }
                }
                out.flush();
            }

            int code = conn.getResponseCode();
            InputStream respIn = code < 400 ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (respIn != null) {
                BufferedReader br = new BufferedReader(new InputStreamReader(respIn, "UTF-8"));
                String l;
                while ((l = br.readLine()) != null) sb.append(l);
                br.close();
            }
            String msg = sb.toString();
            try {
                msg = new JSONObject(msg).optString("mensagem", msg);
            } catch (Exception ignorar) {}
            cb.onComplete(code < 400, msg);
        } catch (Exception e) {
            cb.onComplete(false, cancelar.get() ? "Envio cancelado" : ("Erro no envio: " + e.getMessage()));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---------- Download streaming para Downloads/ControlePC ----------
    public void downloadArquivo(Context ctx, String caminhoRemoto, String nomeArquivo,
                                AtomicBoolean cancelar, TransferListener cb) {
        HttpURLConnection conn = null;
        Uri mediaUri = null;
        File arquivoLegado = null;
        ContentResolver resolver = ctx.getContentResolver();

        try {
            String base = baseUrl();
            if (base.isEmpty()) {
                cb.onComplete(false, "Configure o endereco do PC primeiro");
                return;
            }
            String urlStr = base + "/api/arquivos/baixar?raiz=downloads&caminho="
                    + URLEncoder.encode(caminhoRemoto, "UTF-8");
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("X-Token", getToken());

            int code = conn.getResponseCode();
            if (code >= 400) {
                cb.onComplete(false, "Falha no download (HTTP " + code + ")");
                return;
            }

            long total = conn.getContentLengthLong();
            OutputStream out;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, nomeArquivo);
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ControlePC");
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                mediaUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (mediaUri == null) {
                    cb.onComplete(false, "Nao foi possivel criar arquivo em Downloads");
                    return;
                }
                out = resolver.openOutputStream(mediaUri);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "ControlePC");
                if (!dir.exists()) dir.mkdirs();
                arquivoLegado = new File(dir, nomeArquivo);
                out = new FileOutputStream(arquivoLegado);
            }

            if (out == null) {
                cb.onComplete(false, "Erro ao abrir destino do download");
                return;
            }

            byte[] buf = new byte[65536];
            long baixado = 0;
            try (InputStream in = conn.getInputStream(); OutputStream dest = out) {
                int n;
                long ultimoCb = 0;
                while ((n = in.read(buf)) != -1) {
                    if (cancelar.get()) {
                        conn.disconnect();
                        limparDownloadParcial(resolver, mediaUri, arquivoLegado);
                        cb.onComplete(false, "Download cancelado");
                        return;
                    }
                    dest.write(buf, 0, n);
                    baixado += n;
                    long agora = System.currentTimeMillis();
                    if (agora - ultimoCb > 120 || (total > 0 && baixado == total)) {
                        ultimoCb = agora;
                        cb.onProgress(baixado, total);
                    }
                }
                dest.flush();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                resolver.update(mediaUri, done, null, null);
            }
            cb.onComplete(true, "Salvo em Downloads/ControlePC/" + nomeArquivo);
        } catch (Exception e) {
            limparDownloadParcial(resolver, mediaUri, arquivoLegado);
            cb.onComplete(false, cancelar.get() ? "Download cancelado" : ("Erro no download: " + e.getMessage()));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void limparDownloadParcial(ContentResolver resolver, Uri mediaUri, File arquivoLegado) {
        try {
            if (mediaUri != null) resolver.delete(mediaUri, null, null);
        } catch (Exception ignorar) {}
        try {
            if (arquivoLegado != null && arquivoLegado.exists()) arquivoLegado.delete();
        } catch (Exception ignorar) {}
    }
}
