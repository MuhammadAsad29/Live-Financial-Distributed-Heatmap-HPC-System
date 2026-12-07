package com.financialhpc.distributed;

import com.financialhpc.data.JsonSupport;
import com.financialhpc.model.Ticker;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class BroadcastServer implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(BroadcastServer.class.getName());

    private final ServerSocket serverSocket;
    private final Set<ClientConnection> clients = ConcurrentHashMap.newKeySet();

    public BroadcastServer(int port) throws IOException {
        serverSocket = new ServerSocket(port, 16, InetAddress.getLoopbackAddress());
    }

    public void acceptClients() throws IOException {
        LOGGER.info(() -> "Distributed feed listening on " + serverSocket.getInetAddress()
                + ":" + serverSocket.getLocalPort());
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                ClientConnection client = new ClientConnection(socket);
                clients.add(client);
                LOGGER.info(() -> "Process A connected from " + socket.getRemoteSocketAddress()
                        + " (clients=" + clients.size() + ")");
            } catch (SocketException exception) {
                if (!serverSocket.isClosed()) {
                    throw exception;
                }
            }
        }
    }

    public void publish(Ticker ticker) {
        String packet;
        try {
            packet = JsonSupport.MAPPER.writeValueAsString(ticker);
        } catch (IOException exception) {
            LOGGER.log(Level.SEVERE, "Could not serialize ticker " + ticker.key(), exception);
            return;
        }

        for (ClientConnection client : clients) {
            try {
                client.send(packet);
            } catch (IOException exception) {
                clients.remove(client);
                client.close();
                LOGGER.log(Level.WARNING, "Removed disconnected socket client", exception);
            }
        }
    }

    @Override
    public void close() {
        try {
            serverSocket.close();
        } catch (IOException exception) {
            LOGGER.log(Level.WARNING, "Could not close distributed feed server socket", exception);
        }
        for (ClientConnection client : clients) {
            client.close();
        }
        clients.clear();
    }

    private static final class ClientConnection {
        private final Socket socket;
        private final BufferedWriter writer;

        private ClientConnection(Socket socket) throws IOException {
            this.socket = socket;
            writer = new BufferedWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        private synchronized void send(String packet) throws IOException {
            writer.write(packet);
            writer.newLine();
            writer.flush();
        }

        private void close() {
            try {
                socket.close();
            } catch (IOException exception) {
                LOGGER.log(Level.FINE, "Socket client was already closed", exception);
            }
        }
    }
}
