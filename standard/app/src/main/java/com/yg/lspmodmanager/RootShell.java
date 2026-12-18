package com.yg.lspmodmanager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Runs one shell script through su and returns its combined output. */
final class RootShell {
    static final class Result {
        final int code;
        final String output;

        Result(int code, String output) {
            this.code = code;
            this.output = output == null ? "" : output;
        }
    }

    private RootShell() {
    }

    static Result run(String script, long timeoutSeconds) throws IOException, InterruptedException {
        return run(script, timeoutSeconds, null);
    }

    static Result run(String script, long timeoutSeconds, Consumer<String> onLine)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start();
        StringBuilder all = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    all.append(line).append('\n');
                    if (onLine != null) {
                        try {
                            onLine.accept(line);
                        } catch (RuntimeException ignored) {
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }, "root-output-reader");
        reader.setDaemon(true);
        reader.start();

        boolean finished;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            process.destroy();
            throw e;
        }
        if (!finished) {
            process.destroy();
            try {
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException ignored) {
            }
            reader.join(1000);
            throw new IOException("root 命令超过 " + timeoutSeconds + " 秒未结束");
        }
        reader.join(2000);
        return new Result(process.exitValue(), all.toString().trim());
    }
}
