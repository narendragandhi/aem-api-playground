package com.aemtools.aem.commands;

import com.aemtools.aem.ExitCode;
import com.aemtools.aem.emulator.EmulatorServer;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

@Command(name = "emulator", mixinStandardHelpOptions = true,
    description = "Serve local, stateful AEM content APIs over HTTP")
public class EmulatorCommand implements Callable<Integer> {
    @Option(names = "--port", defaultValue = "4580", description = "Loopback port (0 picks a free port)")
    private int port;

    @Option(names = "--state-dir", description = "Persist content in this directory between runs")
    private Path stateDirectory;

    @Option(names = "--seed", description = "Initial content fixture (JSON file)")
    private Path seed;

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() {
        try (EmulatorServer server = new EmulatorServer(port, stateDirectory, seed)) {
            spec.commandLine().getOut().println("AEM emulator listening at " + server.baseUrl());
            spec.commandLine().getOut().flush();
            // Writes are persisted before HTTP acknowledgement; the OS releases the socket and state lock on exit.
            new CountDownLatch(1).await();
            return ExitCode.SUCCESS;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ExitCode.SUCCESS;
        } catch (IllegalArgumentException e) {
            spec.commandLine().getErr().println(e.getMessage());
            return ExitCode.INVALID_ARGUMENT;
        } catch (IOException e) {
            spec.commandLine().getErr().println("Emulator error: " + e.getMessage());
            return ExitCode.GENERAL_ERROR;
        }
    }
}
