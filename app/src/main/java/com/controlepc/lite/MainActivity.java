package com.controlepc.lite;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {

    private static final int REQ_ESCOLHER_ARQUIVO = 1001;
    private static final int REQ_PERMISSAO_STORAGE = 1002;
    private static final int INTERVALO_STATUS_MS = 5000;

    private interface Resultado {
        void ok(JSONObject r);
    }

    private ApiClient api;
    private Handler handler;
    private boolean visivel = false;
    private int abaAtual = 0;

    private View dotStatus;
    private TextView txtHeaderStatus;
    private final Button[] navBotoes = new Button[4];
    private FrameLayout conteudo;

    // Jogos
    private LinearLayout listaJogos;

    // Arquivos
    private TextView arqCaminho, arqSelecionadoTxt, arqUpTxt, arqDlTxt;
    private ProgressBar arqUpBar, arqDlBar;
    private LinearLayout listaArquivos;
    private String pastaAtual = "";
    private Uri uriSelecionado = null;
    private String nomeSelecionado = "";
    private long tamanhoSelecionado = -1;
    private AtomicBoolean cancelarUploadFlag = null;
    private AtomicBoolean cancelarDownloadFlag = null;
    private String pendenteDownloadCaminho = null;
    private String pendenteDownloadNome = null;

    // Config
    private EditText cfgEndereco, cfgToken, cfgMac;

    private final Runnable loopStatus = new Runnable() {
        @Override
        public void run() {
            if (!visivel) return;
            atualizarStatus();
            handler.postDelayed(this, INTERVALO_STATUS_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        api = new ApiClient(this);
        handler = new Handler(Looper.getMainLooper());

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(UiHelper.COR_BG);
        raiz.addView(criarHeader());

        conteudo = new FrameLayout(this);
        raiz.addView(conteudo, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout[] secoes = {criarSecaoJogos(), criarSecaoArquivos(), criarSecaoEnergia(), criarSecaoConfig()};
        for (LinearLayout s : secoes) {
            ScrollView sv = new ScrollView(this);
            sv.addView(s);
            conteudo.addView(sv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }

        raiz.addView(criarBarraNavegacao());
        setContentView(raiz);

        // Primeira vez: sem configuracao, abre direto em Config
        boolean configurado = !api.getEndereco().isEmpty() && !api.getToken().isEmpty();
        selecionarAba(configurado ? 0 : 3);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visivel = true;
        handler.removeCallbacks(loopStatus);
        handler.post(loopStatus);
    }

    @Override
    protected void onPause() {
        super.onPause();
        visivel = false;
        handler.removeCallbacks(loopStatus);
    }

    // ---------- Chamadas ao servidor ----------
    /** Chama o servidor em segundo plano. Se a resposta for ok=false, mostra a mensagem; senao chama cb. */
    private void chamar(final String metodo, final String rota, final JSONObject body,
                        final int timeoutMs, final Resultado cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject r = api.request(metodo, rota, body, timeoutMs);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!r.optBoolean("ok", true)) {
                                toast(r.optString("mensagem", "Erro"));
                            } else if (cb != null) {
                                cb.ok(r);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { toast(erroAmigavel(e)); }
                    });
                }
            }
        }).start();
    }

    private String erroAmigavel(Exception e) {
        String m = e.getMessage();
        if (e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException
                || e instanceof java.net.UnknownHostException || e instanceof java.net.NoRouteToHostException) {
            return "Não consegui falar com o PC. Veja se o servidor está aberto e se o Wi-Fi é o mesmo.";
        }
        return "Erro: " + (m == null ? e.getClass().getSimpleName() : m);
    }

    /** Chama uma acao e mostra a mensagem devolvida pelo PC. */
    private void acao(String metodo, String rota, JSONObject body, int timeoutMs) {
        chamar(metodo, rota, body, timeoutMs, new Resultado() {
            @Override public void ok(JSONObject r) { toast(r.optString("mensagem", "Comando enviado")); }
        });
    }

    // ---------- Status (bolinha do topo) ----------
    private void atualizarStatus() {
        if (api.baseUrl().isEmpty() || api.getToken().isEmpty()) {
            setStatus(false, "Configure IP e Token");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject st = api.request("GET", "/status", null, 4000);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (st.optBoolean("ok", false)) {
                                setStatus(true, st.optString("nome", "PC") + " • Online");
                            } else {
                                setStatus(false, st.optString("mensagem", "Token inválido"));
                            }
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { setStatus(false, "PC offline"); }
                    });
                }
            }
        }).start();
    }

    private void setStatus(boolean online, String texto) {
        dotStatus.setBackground(UiHelper.caixa(this, online ? UiHelper.COR_VERDE : UiHelper.COR_VERMELHO, 0, 10));
        txtHeaderStatus.setText(texto);
    }

    // ---------- Header e navegacao ----------
    private LinearLayout criarHeader() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        int p = UiHelper.dp(this, 14);
        h.setPadding(p, p, p, p);
        h.setBackgroundColor(Color.parseColor("#0D1320"));

        dotStatus = new View(this);
        dotStatus.setBackground(UiHelper.caixa(this, UiHelper.COR_VERMELHO, 0, 10));
        LinearLayout.LayoutParams lpDot = new LinearLayout.LayoutParams(UiHelper.dp(this, 10), UiHelper.dp(this, 10));
        lpDot.rightMargin = UiHelper.dp(this, 8);
        h.addView(dotStatus, lpDot);

        TextView marca = new TextView(this);
        marca.setText("ControlePC");
        marca.setTextColor(Color.WHITE);
        marca.setTextSize(17);
        marca.setTypeface(null, Typeface.BOLD);
        h.addView(marca, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        txtHeaderStatus = new TextView(this);
        txtHeaderStatus.setText("Desconectado");
        txtHeaderStatus.setTextColor(UiHelper.COR_MUTED);
        txtHeaderStatus.setTextSize(12);
        txtHeaderStatus.setPadding(UiHelper.dp(this, 10), UiHelper.dp(this, 4), UiHelper.dp(this, 10), UiHelper.dp(this, 4));
        txtHeaderStatus.setBackground(UiHelper.caixa(this, UiHelper.COR_CARD2, UiHelper.COR_BORDA, 16));
        h.addView(txtHeaderStatus);
        return h;
    }

    private LinearLayout criarBarraNavegacao() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.parseColor("#0D1320"));
        nav.setPadding(0, UiHelper.dp(this, 4), 0, UiHelper.dp(this, 4));
        String[] nomes = {"Jogos", "Arquivos", "Energia", "Config"};
        for (int i = 0; i < nomes.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(nomes[i]);
            b.setAllCaps(false);
            b.setTextSize(13);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setPadding(0, UiHelper.dp(this, 10), 0, UiHelper.dp(this, 10));
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selecionarAba(idx); }
            });
            navBotoes[i] = b;
            nav.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        return nav;
    }

    private void selecionarAba(int idx) {
        abaAtual = idx;
        for (int i = 0; i < conteudo.getChildCount(); i++) {
            conteudo.getChildAt(i).setVisibility(i == idx ? View.VISIBLE : View.GONE);
            navBotoes[i].setTextColor(i == idx ? UiHelper.COR_CIANO : UiHelper.COR_MUTED);
            navBotoes[i].setTypeface(null, i == idx ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (idx == 0) carregarJogos();
        if (idx == 1) listarArquivos(pastaAtual);
    }

    private LinearLayout criarContainerSecao() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        int p = UiHelper.dp(this, 14);
        ll.setPadding(p, p, p, p);
        return ll;
    }

    // ---------- 1. JOGOS ----------
    private LinearLayout criarSecaoJogos() {
        LinearLayout sec = criarContainerSecao();
        LinearLayout topo = UiHelper.card(this, sec);
        UiHelper.tituloCard(this, topo, "Jogos e programas do PC");
        UiHelper.botao(this, topo, "+ Adicionar jogo ou programa", UiHelper.COR_VERDE, new View.OnClickListener() {
            @Override public void onClick(View v) { abrirDialogJogo(null); }
        });
        UiHelper.botao(this, topo, "Atualizar (aberto / fechado)", UiHelper.COR_CINZA, new View.OnClickListener() {
            @Override public void onClick(View v) { carregarJogos(); }
        });
        listaJogos = new LinearLayout(this);
        listaJogos.setOrientation(LinearLayout.VERTICAL);
        sec.addView(listaJogos);
        return sec;
    }

    private void carregarJogos() {
        if (api.baseUrl().isEmpty()) return;
        chamar("GET", "/api/jogos", null, 6000, new Resultado() {
            @Override public void ok(JSONObject r) { renderizarJogos(r.optJSONArray("itens")); }
        });
    }

    private void renderizarJogos(JSONArray itens) {
        listaJogos.removeAllViews();
        if (itens == null || itens.length() == 0) {
            UiHelper.textoSub(this, listaJogos, "Nenhum jogo cadastrado. Toque em \"+ Adicionar\".");
            return;
        }
        for (int i = 0; i < itens.length(); i++) {
            final JSONObject j = itens.optJSONObject(i);
            if (j == null) continue;
            LinearLayout card = UiHelper.card(this, listaJogos);
            boolean rodando = j.optBoolean("rodando", false);
            boolean existe = j.optBoolean("existe", false);

            TextView titulo = new TextView(this);
            titulo.setText(j.optString("nome", "Jogo") + "  [" + (rodando ? "ABERTO" : "FECHADO") + "]");
            titulo.setTextColor(rodando ? Color.parseColor("#4ADE80") : Color.WHITE);
            titulo.setTextSize(16);
            titulo.setTypeface(null, Typeface.BOLD);
            card.addView(titulo);

            UiHelper.textoSub(this, card, j.optString("categoria", "Jogo")
                    + (existe ? " • Executável OK" : " • Caminho não encontrado no PC"));
            UiHelper.textoSub(this, card, j.optString("executavel", ""));

            LinearLayout botoes = new LinearLayout(this);
            botoes.setOrientation(LinearLayout.HORIZONTAL);
            botoes.setPadding(0, UiHelper.dp(this, 8), 0, 0);
            LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lpB.rightMargin = UiHelper.dp(this, 6);

            botoes.addView(UiHelper.botaoCompacto(this, "Abrir", UiHelper.COR_VERDE, new View.OnClickListener() {
                @Override public void onClick(View v) { abrirJogo(j.optString("id")); }
            }), lpB);
            botoes.addView(UiHelper.botaoCompacto(this, "Editar", UiHelper.COR_AZUL, new View.OnClickListener() {
                @Override public void onClick(View v) { abrirDialogJogo(j); }
            }), lpB);
            botoes.addView(UiHelper.botaoCompacto(this, "Remover", UiHelper.COR_VERMELHO, new View.OnClickListener() {
                @Override public void onClick(View v) { removerJogo(j.optString("id"), j.optString("nome")); }
            }), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(botoes);
        }
    }

    private void abrirJogo(String id) {
        try {
            JSONObject body = new JSONObject();
            body.put("id", id);
            chamar("POST", "/api/jogos/abrir", body, 8000, new Resultado() {
                @Override public void ok(JSONObject r) {
                    toast(r.optString("mensagem", "Comando enviado"));
                    handler.postDelayed(new Runnable() {
                        @Override public void run() { if (abaAtual == 0) carregarJogos(); }
                    }, 2500);
                }
            });
        } catch (Exception e) {
            toast("Erro: " + e.getMessage());
        }
    }

    private void removerJogo(final String id, String nome) {
        new AlertDialog.Builder(this)
                .setMessage("Remover '" + nome + "' da lista?")
                .setPositiveButton("Remover", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            JSONObject body = new JSONObject();
                            body.put("id", id);
                            chamar("POST", "/api/jogos/remover", body, 6000, new Resultado() {
                                @Override public void ok(JSONObject r) {
                                    toast(r.optString("mensagem", "Removido"));
                                    carregarJogos();
                                }
                            });
                        } catch (Exception e) {
                            toast("Erro: " + e.getMessage());
                        }
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void abrirDialogJogo(final JSONObject existente) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setBackgroundColor(UiHelper.COR_CARD);
        int p = UiHelper.dp(this, 16);
        form.setPadding(p, p, p, p);

        final EditText etNome = UiHelper.campo(this, form, "Nome (ex.: Valorant)",
                existente != null ? existente.optString("nome", "") : "", InputType.TYPE_CLASS_TEXT);

        final Spinner spCat = new Spinner(this);
        spCat.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Jogo", "Programa"}));
        if (existente != null && "Programa".equals(existente.optString("categoria"))) {
            spCat.setSelection(1);
        }
        form.addView(spCat);

        final EditText etExe = UiHelper.campo(this, form, "Caminho do .exe (ex.: C:\\Games\\jogo.exe)",
                existente != null ? existente.optString("executavel", "") : "", InputType.TYPE_CLASS_TEXT);
        final EditText etArgs = UiHelper.campo(this, form, "Argumentos (opcional)",
                existente != null ? juntarJsonArray(existente.optJSONArray("argumentos"), " ") : "", InputType.TYPE_CLASS_TEXT);
        final EditText etProcs = UiHelper.campo(this, form, "Nome do processo, ex.: jogo.exe (opcional)",
                existente != null ? juntarJsonArray(existente.optJSONArray("processos"), ", ") : "", InputType.TYPE_CLASS_TEXT);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiHelper.COR_CARD);
        sv.addView(form);

        new AlertDialog.Builder(this)
                .setTitle(existente == null ? "Novo jogo / programa" : "Editar " + existente.optString("nome"))
                .setView(sv)
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            JSONObject body = new JSONObject();
                            if (existente != null) body.put("id", existente.optString("id"));
                            body.put("nome", etNome.getText().toString().trim());
                            body.put("categoria", spCat.getSelectedItem().toString());
                            body.put("executavel", etExe.getText().toString().trim());
                            body.put("argumentos", etArgs.getText().toString().trim());
                            body.put("processos", etProcs.getText().toString().trim());
                            chamar("POST", "/api/jogos/salvar", body, 6000, new Resultado() {
                                @Override public void ok(JSONObject r) {
                                    toast(r.optString("mensagem", "Salvo"));
                                    carregarJogos();
                                }
                            });
                        } catch (Exception e) {
                            toast("Erro: " + e.getMessage());
                        }
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private String juntarJsonArray(JSONArray arr, String sep) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(arr.optString(i, ""));
        }
        return sb.toString();
    }

    // ---------- 2. ARQUIVOS ----------
    private LinearLayout criarSecaoArquivos() {
        LinearLayout sec = criarContainerSecao();

        LinearLayout cUp = UiHelper.card(this, sec);
        UiHelper.tituloCard(this, cUp, "Celular → PC");
        arqSelecionadoTxt = UiHelper.textoSub(this, cUp, "Nenhum arquivo selecionado (limite 4 GB).");
        arqUpBar = UiHelper.barra(this, cUp);
        arqUpTxt = UiHelper.textoSub(this, cUp, "O arquivo vai para a pasta aberta abaixo.");
        UiHelper.botao(this, cUp, "Selecionar foto / vídeo / arquivo", UiHelper.COR_AZUL, new View.OnClickListener() {
            @Override public void onClick(View v) { escolherArquivoNoCelular(); }
        });
        UiHelper.botao(this, cUp, "Enviar para o PC", UiHelper.COR_VERDE, new View.OnClickListener() {
            @Override public void onClick(View v) { iniciarUpload(); }
        });
        UiHelper.botao(this, cUp, "Cancelar envio", UiHelper.COR_VERMELHO, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (cancelarUploadFlag != null) cancelarUploadFlag.set(true);
            }
        });

        LinearLayout cNav = UiHelper.card(this, sec);
        UiHelper.tituloCard(this, cNav, "PC → Celular (pasta Downloads do PC)");
        arqCaminho = UiHelper.textoSub(this, cNav, "Downloads");

        LinearLayout rowNav = new LinearLayout(this);
        rowNav.setOrientation(LinearLayout.HORIZONTAL);
        rowNav.setPadding(0, UiHelper.dp(this, 8), 0, 0);
        Button bVoltar = UiHelper.botaoCompacto(this, "Voltar", UiHelper.COR_CINZA, new View.OnClickListener() {
            @Override public void onClick(View v) { voltarPasta(); }
        });
        Button bNova = UiHelper.botaoCompacto(this, "+ Nova pasta", UiHelper.COR_AZUL, new View.OnClickListener() {
            @Override public void onClick(View v) { dialogCriarPasta(); }
        });
        Button bRec = UiHelper.botaoCompacto(this, "Atualizar", UiHelper.COR_CINZA, new View.OnClickListener() {
            @Override public void onClick(View v) { listarArquivos(pastaAtual); }
        });
        LinearLayout.LayoutParams lpBtn = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpBtn.rightMargin = UiHelper.dp(this, 6);
        rowNav.addView(bVoltar, lpBtn);
        rowNav.addView(bNova, lpBtn);
        rowNav.addView(bRec, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cNav.addView(rowNav);

        arqDlBar = UiHelper.barra(this, cNav);
        arqDlTxt = UiHelper.textoSub(this, cNav, "");
        UiHelper.botao(this, cNav, "Cancelar download", UiHelper.COR_VERMELHO, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (cancelarDownloadFlag != null) cancelarDownloadFlag.set(true);
            }
        });

        listaArquivos = new LinearLayout(this);
        listaArquivos.setOrientation(LinearLayout.VERTICAL);
        sec.addView(listaArquivos);
        return sec;
    }

    private void escolherArquivoNoCelular() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("*/*");
        startActivityForResult(it, REQ_ESCOLHER_ARQUIVO);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_ESCOLHER_ARQUIVO && res == RESULT_OK && data != null && data.getData() != null) {
            uriSelecionado = data.getData();
            nomeSelecionado = "arquivo";
            tamanhoSelecionado = -1;
            try (Cursor c = getContentResolver().query(uriSelecionado, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idxN = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int idxS = c.getColumnIndex(OpenableColumns.SIZE);
                    if (idxN >= 0) nomeSelecionado = c.getString(idxN);
                    if (idxS >= 0) tamanhoSelecionado = c.getLong(idxS);
                }
            } catch (Exception ignorar) {}
            arqSelecionadoTxt.setText("Selecionado: " + nomeSelecionado + " (" + UiHelper.formatarBytes(tamanhoSelecionado) + ")");
        }
    }

    private void iniciarUpload() {
        if (uriSelecionado == null) {
            toast("Selecione um arquivo primeiro");
            return;
        }
        if (cancelarUploadFlag != null && !cancelarUploadFlag.get()) {
            toast("Já existe um envio em andamento");
            return;
        }
        cancelarUploadFlag = new AtomicBoolean(false);
        arqUpBar.setProgress(0);
        arqUpTxt.setText("Enviando " + nomeSelecionado + "...");

        final Uri u = uriSelecionado;
        final String nome = nomeSelecionado;
        final long tam = tamanhoSelecionado;
        final String dest = pastaAtual;
        final AtomicBoolean flag = cancelarUploadFlag;

        new Thread(new Runnable() {
            @Override public void run() {
                api.uploadArquivo(MainActivity.this, u, nome, tam, dest, flag, new ApiClient.TransferListener() {
                    @Override public void onProgress(final long done, final long total) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                                arqUpBar.setProgress(pct);
                                arqUpTxt.setText("Enviando " + pct + "% ("
                                        + UiHelper.formatarBytes(done) + " / " + UiHelper.formatarBytes(total) + ")");
                            }
                        });
                    }

                    @Override public void onComplete(final boolean ok, final String mensagem) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                cancelarUploadFlag = null;
                                arqUpBar.setProgress(ok ? 100 : 0);
                                arqUpTxt.setText(mensagem);
                                toast(mensagem);
                                if (ok) listarArquivos(pastaAtual);
                            }
                        });
                    }
                });
            }
        }).start();
    }

    private void listarArquivos(String caminho) {
        if (api.baseUrl().isEmpty()) return;
        String q;
        try {
            q = java.net.URLEncoder.encode(caminho == null ? "" : caminho, "UTF-8");
        } catch (Exception e) {
            q = "";
        }
        chamar("GET", "/api/arquivos/listar?raiz=downloads&caminho=" + q, null, 8000, new Resultado() {
            @Override public void ok(JSONObject r) {
                pastaAtual = r.optString("caminho_atual", "");
                arqCaminho.setText("Downloads" + (pastaAtual.isEmpty() ? "" : " / " + pastaAtual));
                renderizarArquivos(r.optJSONArray("itens"));
            }
        });
    }

    private void renderizarArquivos(JSONArray itens) {
        listaArquivos.removeAllViews();
        if (itens == null || itens.length() == 0) {
            UiHelper.textoSub(this, listaArquivos, "Pasta vazia.");
            return;
        }
        for (int i = 0; i < itens.length(); i++) {
            final JSONObject it = itens.optJSONObject(i);
            if (it == null) continue;
            final boolean dir = it.optBoolean("eh_dir", false);
            final String nome = it.optString("nome", "");
            final String caminho = it.optString("caminho", "");
            String ext = it.optString("extensao", "");
            long tam = it.optLong("tamanho", 0);

            LinearLayout card = UiHelper.card(this, listaArquivos);
            TextView tvNome = new TextView(this);
            tvNome.setText((dir ? "[PASTA] " : "") + nome);
            tvNome.setTextColor(dir ? UiHelper.COR_CIANO : Color.WHITE);
            tvNome.setTextSize(14);
            tvNome.setTypeface(null, Typeface.BOLD);
            card.addView(tvNome);

            UiHelper.textoSub(this, card, dir ? "Pasta"
                    : ((ext.isEmpty() ? "Arquivo" : ext.toUpperCase()) + " • " + UiHelper.formatarBytes(tam)));

            if (dir) {
                UiHelper.botao(this, card, "Abrir pasta", UiHelper.COR_CINZA, new View.OnClickListener() {
                    @Override public void onClick(View v) { listarArquivos(caminho); }
                });
            } else {
                UiHelper.botao(this, card, "Baixar para o celular", UiHelper.COR_AZUL, new View.OnClickListener() {
                    @Override public void onClick(View v) { iniciarDownloadComPermissao(caminho, nome); }
                });
            }
        }
    }

    private void voltarPasta() {
        if (pastaAtual == null || pastaAtual.isEmpty()) return;
        int idx = pastaAtual.lastIndexOf('/');
        listarArquivos(idx > 0 ? pastaAtual.substring(0, idx) : "");
    }

    private void dialogCriarPasta() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(UiHelper.COR_CARD);
        int p = UiHelper.dp(this, 16);
        wrap.setPadding(p, p, p, p);
        final EditText et = UiHelper.campo(this, wrap, "Nome da nova pasta", "", InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this)
                .setTitle("Criar pasta no PC")
                .setView(wrap)
                .setPositiveButton("Criar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String nome = et.getText().toString().trim();
                        if (nome.isEmpty()) return;
                        try {
                            JSONObject body = new JSONObject();
                            body.put("raiz", "downloads");
                            body.put("caminho", pastaAtual);
                            body.put("nome", nome);
                            chamar("POST", "/api/arquivos/criar-pasta", body, 6000, new Resultado() {
                                @Override public void ok(JSONObject r) {
                                    toast(r.optString("mensagem", "Pasta criada"));
                                    listarArquivos(pastaAtual);
                                }
                            });
                        } catch (Exception e) {
                            toast("Erro: " + e.getMessage());
                        }
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void iniciarDownloadComPermissao(String caminho, String nome) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendenteDownloadCaminho = caminho;
            pendenteDownloadNome = nome;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERMISSAO_STORAGE);
            return;
        }
        iniciarDownload(caminho, nome);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_PERMISSAO_STORAGE && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
            if (pendenteDownloadCaminho != null) {
                iniciarDownload(pendenteDownloadCaminho, pendenteDownloadNome);
                pendenteDownloadCaminho = null;
                pendenteDownloadNome = null;
            }
        } else if (req == REQ_PERMISSAO_STORAGE) {
            toast("Permissão de armazenamento necessária para salvar em Downloads");
        }
    }

    private void iniciarDownload(final String caminho, final String nome) {
        if (cancelarDownloadFlag != null && !cancelarDownloadFlag.get()) {
            toast("Já existe um download em andamento");
            return;
        }
        cancelarDownloadFlag = new AtomicBoolean(false);
        arqDlBar.setProgress(0);
        arqDlTxt.setText("Baixando " + nome + "...");
        final AtomicBoolean flag = cancelarDownloadFlag;

        new Thread(new Runnable() {
            @Override public void run() {
                api.downloadArquivo(MainActivity.this, caminho, nome, flag, new ApiClient.TransferListener() {
                    @Override public void onProgress(final long done, final long total) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                                arqDlBar.setProgress(pct);
                                arqDlTxt.setText("Baixando " + pct + "% (" + UiHelper.formatarBytes(done)
                                        + (total > 0 ? (" / " + UiHelper.formatarBytes(total)) : "") + ")");
                            }
                        });
                    }

                    @Override public void onComplete(final boolean ok, final String mensagem) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                cancelarDownloadFlag = null;
                                arqDlBar.setProgress(ok ? 100 : 0);
                                arqDlTxt.setText(mensagem);
                                toast(mensagem);
                            }
                        });
                    }
                });
            }
        }).start();
    }

    // ---------- 3. ENERGIA ----------
    private LinearLayout criarSecaoEnergia() {
        LinearLayout sec = criarContainerSecao();
        LinearLayout c = UiHelper.card(this, sec);
        UiHelper.tituloCard(this, c, "Energia do PC");
        UiHelper.botao(this, c, "LIGAR PC", UiHelper.COR_VERDE, new View.OnClickListener() {
            @Override public void onClick(View v) { ligarWol(); }
        });
        UiHelper.botao(this, c, "Suspender", UiHelper.COR_AZUL, new View.OnClickListener() {
            @Override public void onClick(View v) { enviarEnergia("suspender", "Suspender o PC agora?"); }
        });
        UiHelper.botao(this, c, "Reiniciar", UiHelper.COR_AMBAR, new View.OnClickListener() {
            @Override public void onClick(View v) { enviarEnergia("reiniciar", "Reiniciar o PC?"); }
        });
        UiHelper.botao(this, c, "Desligar", UiHelper.COR_VERMELHO, new View.OnClickListener() {
            @Override public void onClick(View v) { enviarEnergia("desligar", "Desligar o PC?"); }
        });
        UiHelper.botao(this, c, "Cancelar desligamento / reinício", UiHelper.COR_CINZA, new View.OnClickListener() {
            @Override public void onClick(View v) { enviarEnergia("cancelar", null); }
        });
        UiHelper.textoSub(this, c, "Desligar e reiniciar levam 10 segundos; dá tempo de cancelar.");
        UiHelper.textoSub(this, c, "\"Ligar PC\" usa Wake-on-LAN: o PC precisa estar no cabo de rede e com a opção ativada na BIOS.");
        return sec;
    }

    private void ligarWol() {
        new Thread(new Runnable() {
            @Override public void run() {
                String m;
                try {
                    m = api.enviarWol(api.getMac(), api.getEndereco());
                } catch (Exception e) {
                    m = e.getMessage() == null ? "Erro ao enviar Wake-on-LAN" : e.getMessage();
                }
                final String msg = m;
                runOnUiThread(new Runnable() {
                    @Override public void run() { toast(msg); }
                });
            }
        }).start();
    }

    private void enviarEnergia(final String acao, String pergunta) {
        if (pergunta == null) {
            acao("POST", "/" + acao, null, 8000);
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(pergunta)
                .setPositiveButton("Sim", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        acao("POST", "/" + acao, null, 8000);
                    }
                })
                .setNegativeButton("Não", null)
                .show();
    }

    // ---------- 4. CONFIG ----------
    private LinearLayout criarSecaoConfig() {
        LinearLayout sec = criarContainerSecao();
        LinearLayout c = UiHelper.card(this, sec);
        UiHelper.tituloCard(this, c, "Conexão com o PC");

        cfgEndereco = UiHelper.campo(this, c, "Endereço do PC (ex.: 192.168.1.50:5000)",
                api.getEndereco(), InputType.TYPE_CLASS_TEXT);
        cfgToken = UiHelper.campo(this, c, "Token do servidor",
                api.getToken(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        cfgMac = UiHelper.campo(this, c, "MAC do PC (ex.: AA:BB:CC:DD:EE:FF)",
                api.getMac(), InputType.TYPE_CLASS_TEXT);

        UiHelper.botao(this, c, "Salvar e testar conexão", UiHelper.COR_VERDE, new View.OnClickListener() {
            @Override public void onClick(View v) { salvarETestar(); }
        });
        UiHelper.textoSub(this, c, "Esses três dados aparecem na janela do servidor no PC. Celular e PC precisam estar no mesmo Wi-Fi.");
        return sec;
    }

    private void salvarETestar() {
        api.salvarConfig(
                cfgEndereco.getText().toString(),
                cfgToken.getText().toString(),
                cfgMac.getText().toString(),
                api.getIntervaloMs());
        toast("Testando conexão...");
        new Thread(new Runnable() {
            @Override public void run() {
                String m;
                try {
                    JSONObject st = api.request("GET", "/status", null, 5000);
                    if (st.optBoolean("ok", false)) {
                        m = "Conectado a " + st.optString("nome", "PC") + "!";
                    } else {
                        m = st.optString("mensagem", "Token inválido");
                    }
                } catch (Exception e) {
                    m = erroAmigavel(e);
                }
                final String msg = m;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        toast(msg);
                        atualizarStatus();
                    }
                });
            }
        }).start();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
