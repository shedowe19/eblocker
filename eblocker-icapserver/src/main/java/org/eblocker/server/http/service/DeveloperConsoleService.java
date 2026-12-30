package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.developer.DeveloperConsoleTicket;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * Issues single-use tickets for the developer web console and manages the
 * privileged console PTY processes. Tickets and console bytes are never logged.
 */
@Singleton
public class DeveloperConsoleService {

    private static final Logger log = LoggerFactory.getLogger(DeveloperConsoleService.class);

    public static final String CONSOLE_PATH = "/api/adminconsole/developer/console";
    public static final int TICKET_TTL_SECONDS = 30;
    public static final Duration SESSION_IDLE_TIMEOUT = Duration.ofMinutes(15);

    private static final String CONSOLE_SCRIPT = "developer_console";
    private static final String CONSOLE_STOP_SCRIPT = "developer_console_stop";
    private static final long STOP_COMMAND_TIMEOUT_SECONDS = 4;
    private static final int TICKET_BYTES = 32;
    private static final int READ_BUFFER_SIZE = 4096;
    private static final int MAX_PENDING_INPUT_CHUNKS = 64;
    private static final byte[] INPUT_POISON = new byte[0];
    private static final long PROCESS_DESTROY_TIMEOUT_SECONDS = 1;
    private static final long THREAD_JOIN_TIMEOUT_MILLIS = 1000;

    private final DeveloperModeService modeService;
    private final List<String> command;
    private final List<String> stopCommand;
    private final LongSupplier clockMillis;
    private final long ticketTtlMillis;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, TicketEntry> tickets = new ConcurrentHashMap<>();
    private final Set<ConsoleSession> sessions = ConcurrentHashMap.newKeySet();

    @Inject
    public DeveloperConsoleService(DeveloperModeService modeService,
                                   @Named("script.wrapper.path") String scriptWrapperPath) {
        this(modeService, List.of(scriptWrapperPath, CONSOLE_SCRIPT),
                List.of(scriptWrapperPath, CONSOLE_STOP_SCRIPT),
                System::currentTimeMillis, TICKET_TTL_SECONDS * 1000L);
    }

    public DeveloperConsoleService(DeveloperModeService modeService,
                                   List<String> command,
                                   LongSupplier clockMillis,
                                   long ticketTtlMillis) {
        this(modeService, command, null, clockMillis, ticketTtlMillis);
    }

    private DeveloperConsoleService(DeveloperModeService modeService,
                                    List<String> command,
                                    List<String> stopCommand,
                                    LongSupplier clockMillis,
                                    long ticketTtlMillis) {
        if (modeService == null) {
            throw new IllegalArgumentException("DeveloperModeService must not be null");
        }
        if (command == null || command.isEmpty()) {
            throw new IllegalArgumentException("Console command must not be empty");
        }
        this.modeService = modeService;
        this.command = List.copyOf(command);
        this.stopCommand = stopCommand == null ? null : List.copyOf(stopCommand);
        this.clockMillis = clockMillis != null ? clockMillis : System::currentTimeMillis;
        this.ticketTtlMillis = ticketTtlMillis > 0
                ? ticketTtlMillis
                : TICKET_TTL_SECONDS * 1000L;
        modeService.addTeardownListener(this::onTeardown);
    }

    public boolean isActive() {
        return modeService.isActive();
    }

    public DeveloperConsoleTicket issueTicket(AppContext appContext) {
        requireActive();
        if (appContext != AppContext.ADMINCONSOLE) {
            throw new ForbiddenException("error.token.invalidContext");
        }
        long now = clockMillis.getAsLong();
        cleanupExpiredTickets(now);
        byte[] random = new byte[TICKET_BYTES];
        String value;
        TicketEntry entry = new TicketEntry(appContext, now + ticketTtlMillis);
        do {
            secureRandom.nextBytes(random);
            value = HexFormat.of().formatHex(random);
        } while (tickets.putIfAbsent(value, entry) != null);
        return new DeveloperConsoleTicket(value, (int) (ticketTtlMillis / 1000L));
    }

    public boolean consumeTicket(String ticket) {
        if (ticket == null || ticket.isEmpty() || !modeService.isActive()) {
            return false;
        }
        long now = clockMillis.getAsLong();
        cleanupExpiredTickets(now);
        TicketEntry entry = tickets.remove(ticket);
        return entry != null
                && entry.appContext == AppContext.ADMINCONSOLE
                && now < entry.expiresAtMillis;
    }

    public int pendingTicketCount() {
        cleanupExpiredTickets(clockMillis.getAsLong());
        return tickets.size();
    }

    public ConsoleSession openSession(ConsoleClient client) {
        requireActive();
        if (client == null) {
            throw new IllegalArgumentException("Console client must not be null");
        }
        Process process;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
        } catch (IOException e) {
            log.warn("Could not start developer console process: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("Could not start developer console process", e);
        }
        ConsoleSession session = new ConsoleSession(process, client, stopCommand);
        sessions.add(session);
        session.start();
        return session;
    }

    public int activeSessionCount() {
        return sessions.size();
    }

    public void terminateAllSessions() {
        for (ConsoleSession session : new ArrayList<>(sessions)) {
            session.close();
        }
    }

    private void onTeardown() {
        tickets.clear();
        terminateAllSessions();
    }

    private void requireActive() {
        if (!modeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }

    private void cleanupExpiredTickets(long now) {
        tickets.forEach((key, entry) -> {
            if (now >= entry.expiresAtMillis) {
                tickets.remove(key, entry);
            }
        });
    }

    private static final class TicketEntry {
        private final AppContext appContext;
        private final long expiresAtMillis;

        private TicketEntry(AppContext appContext, long expiresAtMillis) {
            this.appContext = appContext;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    public interface ConsoleClient {
        void sendBinary(byte[] data, SendCallback callback);

        void close();
    }

    public interface SendCallback {
        void succeed();

        void fail(Throwable error);
    }

    public final class ConsoleSession implements AutoCloseable {
        private final Process process;
        private final ConsoleClient client;
        private final List<String> stopCommand;
        private final OutputStream processInput;
        private final BlockingQueue<byte[]> inputQueue =
                new ArrayBlockingQueue<>(MAX_PENDING_INPUT_CHUNKS);
        private final Thread inputThread;
        private final Thread outputThread;
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicBoolean overflowCloseStarted = new AtomicBoolean(false);
        private final AtomicReference<CompletableFuture<Void>> pendingSend = new AtomicReference<>();

        private ConsoleSession(Process process, ConsoleClient client, List<String> stopCommand) {
            this.process = process;
            this.client = client;
            this.stopCommand = stopCommand;
            this.processInput = process.getOutputStream();
            this.inputThread = new Thread(this::pumpInput, "developer-console-input");
            this.inputThread.setDaemon(true);
            this.outputThread = new Thread(this::pumpOutput, "developer-console-output");
            this.outputThread.setDaemon(true);
        }

        private void start() {
            inputThread.start();
            outputThread.start();
        }

        private void pumpInput() {
            try {
                while (!closed.get()) {
                    byte[] chunk = inputQueue.take();
                    if (chunk == INPUT_POISON || closed.get()) {
                        break;
                    }
                    try {
                        processInput.write(chunk);
                        processInput.flush();
                    } catch (IOException e) {
                        break;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                if (!closed.get()) {
                    close();
                }
                closeProcessInput();
            }
        }

        private void pumpOutput() {
            byte[] buffer = new byte[READ_BUFFER_SIZE];
            try (InputStream output = process.getInputStream()) {
                int read;
                while (!closed.get() && (read = output.read(buffer)) >= 0) {
                    if (read == 0) {
                        continue;
                    }
                    byte[] chunk = new byte[read];
                    System.arraycopy(buffer, 0, chunk, 0, read);
                    if (!sendToClient(chunk)) {
                        break;
                    }
                }
            } catch (IOException e) {
                // stream closed while the process is being stopped
            }
            if (!closed.get()) {
                close();
            }
        }

        private boolean sendToClient(byte[] chunk) {
            if (closed.get()) {
                return false;
            }
            CompletableFuture<Void> completion = new CompletableFuture<>();
            pendingSend.set(completion);
            if (closed.get()) {
                pendingSend.compareAndSet(completion, null);
                return false;
            }
            try {
                client.sendBinary(chunk, new SendCallback() {
                    @Override
                    public void succeed() {
                        completion.complete(null);
                    }

                    @Override
                    public void fail(Throwable error) {
                        completion.completeExceptionally(
                                error != null ? error : new IOException("WebSocket send failed"));
                    }
                });
            } catch (RuntimeException e) {
                completion.completeExceptionally(e);
            }
            try {
                completion.get();
                return !closed.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (ExecutionException e) {
                return false;
            } finally {
                pendingSend.compareAndSet(completion, null);
            }
        }

        /**
         * Queues console input for the dedicated writer thread. Never blocks on
         * the PTY or on a slow process; closes the session if the queue is full.
         */
        public void write(byte[] data) {
            if (data == null || data.length == 0 || closed.get()) {
                return;
            }
            byte[] chunk = Arrays.copyOf(data, data.length);
            if (!inputQueue.offer(chunk) && overflowCloseStarted.compareAndSet(false, true)) {
                Thread closer = new Thread(this::close, "developer-console-close");
                closer.setDaemon(true);
                closer.start();
            }
        }

        public boolean isProcessAlive() {
            return process.isAlive();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            sessions.remove(this);
            inputQueue.clear();
            inputQueue.offer(INPUT_POISON);
            // Kill the process tree first so a blocked PTY write unblocks before
            // we ever touch the process's stdin stream.
            destroyProcessTree();
            CompletableFuture<Void> pending = pendingSend.getAndSet(null);
            if (pending != null) {
                pending.completeExceptionally(new CancellationException("Console session closed"));
            }
            try {
                process.getInputStream().close();
            } catch (IOException ignored) {
                // stream already closed
            }
            try {
                process.getErrorStream().close();
            } catch (IOException ignored) {
                // stream already closed
            }
            boolean inputStopped = stopThread(inputThread);
            boolean outputStopped = stopThread(outputThread);
            if (inputStopped) {
                closeProcessInput();
            }
            if (!outputStopped) {
                log.debug("Developer console output thread did not stop in time");
            }
            try {
                client.close();
            } catch (Throwable ignored) {
                // transport already closed (Jetty may throw checked-IO sneaky exceptions during close handshake)
            }
        }

        private boolean stopThread(Thread thread) {
            if (thread == null || thread == Thread.currentThread() || !thread.isAlive()) {
                return true;
            }
            thread.interrupt();
            try {
                thread.join(THREAD_JOIN_TIMEOUT_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return !thread.isAlive();
        }

        private void closeProcessInput() {
            try {
                processInput.close();
            } catch (IOException ignored) {
                // process is being stopped
            }
        }

        private void runStopCommand() {
            if (stopCommand == null) {
                return;
            }
            List<String> invocation = new java.util.ArrayList<>(stopCommand);
            invocation.add(Long.toString(process.pid()));
            try {
                Process stop = new ProcessBuilder(invocation)
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
                if (!stop.waitFor(STOP_COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    stop.destroyForcibly();
                }
            } catch (IOException e) {
                log.debug("Could not run developer console stop helper: {}", e.getClass().getSimpleName());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void destroyProcessTree() {
            runStopCommand();
            process.descendants().forEach(handle -> {
                try {
                    handle.destroy();
                } catch (RuntimeException ignored) {
                    // process already gone
                }
            });
            process.destroy();
            try {
                if (!process.waitFor(PROCESS_DESTROY_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    process.descendants().forEach(handle -> {
                        try {
                            handle.destroyForcibly();
                        } catch (RuntimeException ignored) {
                            // process already gone
                        }
                    });
                    process.destroyForcibly();
                    process.waitFor(PROCESS_DESTROY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.descendants().forEach(handle -> {
                    try {
                        handle.destroyForcibly();
                    } catch (RuntimeException ignored) {
                        // process already gone
                    }
                });
                process.destroyForcibly();
            }
        }
    }
}
