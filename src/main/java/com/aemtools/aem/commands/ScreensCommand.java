package com.aemtools.aem.commands;

import com.aemtools.aem.CliFlags;
import com.aemtools.aem.api.ScreensApi;
import com.aemtools.aem.client.AemApiClient;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

@Command(name = "screens", mixinStandardHelpOptions = true, description = "Inspect AEM Screens inventory")
public class ScreensCommand implements Runnable {
    @Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(name = "inventory", mixinStandardHelpOptions = true, description = "Read a Screens Siren resource")
    public int inventory(@Option(names = "--path", defaultValue = "/content/screens") String path) {
        try (AemApiClient client = new AemApiClient()) {
            if (CliFlags.dryRunMode || CliFlags.mockMode) {
                spec.commandLine().getOut().println("Would GET " + ScreensApi.resourcePath(path));
            } else {
                spec.commandLine().getOut().println(new ScreensApi(client).inventory(path).toPrettyString());
            }
            return 0;
        } catch (Exception e) {
            spec.commandLine().getErr().println("Screens inventory failed: " + e.getMessage());
            return 1;
        }
    }
}
