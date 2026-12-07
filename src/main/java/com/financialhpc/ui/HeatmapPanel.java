package com.financialhpc.ui;

import com.financialhpc.model.AnalyticsResult;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.text.DecimalFormat;
import java.util.List;
import java.util.function.Supplier;

public final class HeatmapPanel extends JPanel {
    private static final Color BACKGROUND = new Color(9, 15, 30);
    private static final DecimalFormat PRICE_FORMAT = new DecimalFormat("#,##0.0000");
    private static final DecimalFormat PERCENT_FORMAT = new DecimalFormat("+0.00%;-0.00%");

    private final Supplier<List<AnalyticsResult>> resultsSupplier;

    public HeatmapPanel(Supplier<List<AnalyticsResult>> resultsSupplier) {
        this.resultsSupplier = resultsSupplier;
        setBackground(BACKGROUND);
        setPreferredSize(new Dimension(900, 600));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            List<AnalyticsResult> results = resultsSupplier.get();
            if (results.isEmpty()) {
                g.setColor(Color.WHITE);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
                g.drawString("Waiting for Binance and Coinbase live ticks...", 32, 54);
                return;
            }

            int columns = Math.min(4, results.size());
            int rows = (results.size() + columns - 1) / columns;
            int gap = 14;
            int cellWidth = (getWidth() - gap * (columns + 1)) / columns;
            int cellHeight = Math.max(100, (getHeight() - gap * (rows + 1)) / rows);
            long now = System.currentTimeMillis();
            for (int index = 0; index < results.size(); index++) {
                int column = index % columns;
                int row = index / columns;
                int x = gap + column * (cellWidth + gap);
                int y = gap + row * (cellHeight + gap);
                drawCell(g, results.get(index), x, y, cellWidth, cellHeight, now);
            }
        } finally {
            g.dispose();
        }
    }

    private static void drawCell(
            Graphics2D g,
            AnalyticsResult result,
            int x,
            int y,
            int width,
            int height,
            long now) {
        double change = result.ticker().changePercent();
        boolean positive = change >= 0.0;
        Color glow = positive ? new Color(0, 238, 135) : new Color(255, 65, 92);
        float pulse = (float) (0.78 + 0.22 * Math.sin(now / 310.0));
        Color base = new Color(
                (int) (glow.getRed() * pulse * 0.40),
                (int) (glow.getGreen() * pulse * 0.40),
                (int) (glow.getBlue() * pulse * 0.40));
        g.setPaint(new GradientPaint(x, y, base, x + width, y + height, BACKGROUND));
        g.fillRoundRect(x, y, width, height, 20, 20);
        g.setColor(glow);
        g.drawRoundRect(x, y, width, height, 20, 20);

        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        g.drawString(result.ticker().symbol(), x + 16, y + 29);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        g.setColor(new Color(210, 220, 238));
        g.drawString(result.ticker().exchange(), x + 16, y + 48);

        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 18));
        g.drawString("$" + PRICE_FORMAT.format(result.ticker().price()), x + 16, y + 75);
        g.setColor(glow);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
        g.drawString(PERCENT_FORMAT.format(change / 100.0), x + 16, y + 99);

        g.setColor(new Color(220, 228, 242));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        String details = "MA " + PRICE_FORMAT.format(result.movingAverage())
                + "  SD " + PRICE_FORMAT.format(result.volatility())
                + "  Vol " + String.format("%.1f%%", result.volumeSpikePercent());
        g.drawString(details, x + 16, y + height - 14);
    }
}
