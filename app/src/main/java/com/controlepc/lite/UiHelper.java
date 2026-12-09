package com.controlepc.lite;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public final class UiHelper {
    public static final int COR_BG = Color.parseColor("#090D16");
    public static final int COR_CARD = Color.parseColor("#111827");
    public static final int COR_CARD2 = Color.parseColor("#172033");
    public static final int COR_BORDA = Color.parseColor("#24324A");
    public static final int COR_TEXTO = Color.parseColor("#E5EDF7");
    public static final int COR_MUTED = Color.parseColor("#8B9BB4");
    public static final int COR_CIANO = Color.parseColor("#00E5FF");
    public static final int COR_VERDE = Color.parseColor("#16A34A");
    public static final int COR_AMBAR = Color.parseColor("#D97706");
    public static final int COR_VERMELHO = Color.parseColor("#DC2626");
    public static final int COR_AZUL = Color.parseColor("#2563EB");
    public static final int COR_ROXO = Color.parseColor("#7C3AED");
    public static final int COR_CINZA = Color.parseColor("#334155");

    private UiHelper() {}

    public static int dp(Context ctx, int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable caixa(Context ctx, int fundo, int borda, int raioDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fundo);
        gd.setCornerRadius(dp(ctx, raioDp));
        if (borda != 0) {
            gd.setStroke(dp(ctx, 1), borda);
        }
        return gd;
    }

    public static LinearLayout card(Context ctx, LinearLayout pai) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        int p = dp(ctx, 14);
        ll.setPadding(p, p, p, p);
        ll.setBackground(caixa(ctx, COR_CARD, COR_BORDA, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(ctx, 10);
        pai.addView(ll, lp);
        return ll;
    }

    public static TextView tituloCard(Context ctx, LinearLayout pai, String texto) {
        TextView tv = new TextView(ctx);
        tv.setText(texto.toUpperCase());
        tv.setTextColor(COR_MUTED);
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(ctx, 6);
        pai.addView(tv, lp);
        return tv;
    }

    public static TextView textoGrande(Context ctx, LinearLayout pai, String inicial, int cor) {
        TextView tv = new TextView(ctx);
        tv.setText(inicial);
        tv.setTextColor(cor);
        tv.setTextSize(24);
        tv.setTypeface(null, Typeface.BOLD);
        pai.addView(tv);
        return tv;
    }

    public static TextView textoSub(Context ctx, LinearLayout pai, String inicial) {
        TextView tv = new TextView(ctx);
        tv.setText(inicial);
        tv.setTextColor(COR_MUTED);
        tv.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(ctx, 3);
        pai.addView(tv, lp);
        return tv;
    }

    public static ProgressBar barra(Context ctx, LinearLayout pai) {
        ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 8));
        lp.topMargin = dp(ctx, 8);
        pai.addView(pb, lp);
        return pb;
    }

    public static EditText campo(Context ctx, LinearLayout pai, String dica, String valor, int inputType) {
        EditText et = new EditText(ctx);
        et.setHint(dica);
        et.setText(valor);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(COR_MUTED);
        et.setTextSize(14);
        et.setSingleLine(true);
        et.setInputType(inputType);
        int p = dp(ctx, 12);
        et.setPadding(p, p, p, p);
        et.setBackground(caixa(ctx, COR_CARD2, COR_BORDA, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(ctx, 8);
        pai.addView(et, lp);
        return et;
    }

    public static Button botao(Context ctx, LinearLayout pai, String texto, int cor, View.OnClickListener acao) {
        Button b = new Button(ctx);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setTypeface(null, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(caixa(ctx, cor, 0, 10));
        b.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 46));
        lp.topMargin = dp(ctx, 8);
        pai.addView(b, lp);
        return b;
    }

    public static Button botaoCompacto(Context ctx, String texto, int cor, View.OnClickListener acao) {
        Button b = new Button(ctx);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(12);
        b.setTypeface(null, Typeface.BOLD);
        int px = dp(ctx, 12);
        int py = dp(ctx, 6);
        b.setPadding(px, py, px, py);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setBackground(caixa(ctx, cor, 0, 8));
        b.setOnClickListener(acao);
        return b;
    }

    public static String formatarBytes(long bytes) {
        if (bytes < 0) return "--";
        String[] un = {"B", "KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = 0;
        while (v >= 1024.0 && i < un.length - 1) {
            v /= 1024.0;
            i++;
        }
        return String.format(java.util.Locale.US, i == 0 ? "%.0f %s" : "%.1f %s", v, un[i]);
    }
}
