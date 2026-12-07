package com.financialhpc.ui;

import com.financialhpc.concurrent.HyperThreadDetector;
import com.financialhpc.concurrent.MasterAggregator;
import com.financialhpc.concurrent.SyncPortfolioLedger;
import com.financialhpc.data.SharedMemoryStore;
import com.financialhpc.distributed.DistributedReceiver;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.OptionalInt;

public final class HeatmapFrame extends JFrame {
    private final JLabel statusLabel = new JLabel("Starting data feeds...", SwingConstants.LEFT);
    private final JLabel healthLabel = new JLabel("", SwingConstants.RIGHT);
    private final SharedMemoryStore store;
    private final SyncPortfolioLedger ledger;
    private final MasterAggregator aggregator;
    private final DistributedReceiver receiver;
    private final int logicalProcessors = HyperThreadDetector.logicalProcessorCount();
    private final OptionalInt physicalCores = HyperThreadDetector.physicalCoreCount();

    public HeatmapFrame(
            SharedMemoryStore store,
            SyncPortfolioLedger ledger,
            MasterAggregator aggregator,
            DistributedReceiver receiver,
            Runnable shutdownAction) {
        super("Live Financial Distributed Heatmap & HPC");
        this.store = store;
        this.ledger = ledger;
        this.aggregator = aggregator;
        this.receiver = receiver;

        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        getContentPane().setBackground(new Color(9, 15, 30));
        add(createHud(), BorderLayout.NORTH);
        add(new HeatmapPanel(ledger::snapshot), BorderLayout.CENTER);
        setSize(1100, 740);
        setLocationRelativeTo(null);

        Timer refresh = new Timer(500, event -> refreshHud());
        refresh.start();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                refresh.stop();
                shutdownAction.run();
            }
        });
    }

    private JPanel createHud() {
        JPanel hud = new JPanel(new BorderLayout(12, 4));
        hud.setBackground(new Color(17, 26, 46));
        hud.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 14, 10, 14));
        statusLabel.setForeground(new Color(0, 238, 160));
        statusLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        healthLabel.setForeground(new Color(215, 225, 240));
        healthLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        hud.add(statusLabel, BorderLayout.WEST);
        hud.add(healthLabel, BorderLayout.EAST);
        return hud;
    }

    private void refreshHud() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::refreshHud);
            return;
        }
        statusLabel.setText("Ticks " + store.tickCount() + "  |  " + aggregator.status());
        String physical = physicalCores.isPresent()
                ? Integer.toString(physicalCores.getAsInt())
                : "unknown";
        healthLabel.setText("Workers " + aggregator.activeWorkerCount() + "/3"
                + "  |  CPU cores " + physical + " physical / " + logicalProcessors + " logical"
                + "  |  Coinbase socket: " + receiver.status());
        repaint();
    }
}
