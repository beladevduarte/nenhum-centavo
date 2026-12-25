package nenhumcentavo.operador;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import com.sun.net.httpserver.HttpServer;

/** Responde às sondas do Kubernetes em /saude: 200 se está bem, 503 se não. */
final class Saude {

    static HttpServer servir(int porta, BooleanSupplier estaBem) throws IOException {
        HttpServer servidor = HttpServer.create(new InetSocketAddress(porta), 0);
        servidor.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        servidor.createContext("/saude", troca -> {
            try (troca) {
                troca.sendResponseHeaders(estaBem.getAsBoolean() ? 200 : 503, -1);
            }
        });
        servidor.start();
        return servidor;
    }

    private Saude() {
    }
}
