
package com.filza.cli;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static com.filza.cli.Shell.BOLD;
import static com.filza.cli.Shell.DIM;
import static com.filza.cli.Shell.LAVENDER;
import static com.filza.cli.Shell.PURPLE;
import static com.filza.cli.Shell.RED;
import static com.filza.cli.Shell.RESET;
import static com.filza.cli.Shell.WHITE;
import com.filza.engine.DatabaseEngine;

public class CommandProcessor {

    private final DatabaseEngine engine;

    public CommandProcessor(DatabaseEngine engine) {
        this.engine = engine;
    }

    public boolean process(String input) {

        String command = input.trim().toUpperCase(Locale.ROOT);

        if (command.isEmpty()) {
            return true;
        }

        switch (command) {

            case "HELP" -> showHelp();

            case "VERSION" -> showVersion();

            case "STATUS" -> showStatus();

            case "ABOUT" -> showAbout();

            case "CLEAR" -> clearScreen();

            case "BANNER" -> showBanner();

            case "TIME" -> showTime();

            case "SYSINFO" -> showSystemInfo();

            case "EXIT" -> {
                System.out.println(
                        "\n" + LAVENDER +
                        "Shutting down FilzaDB..." + RESET
                );
                return false;
            }

            default -> System.out.println(
                    RED + "\nUnknown command: " + input +
                    "\nType HELP to see available commands." +
                    RESET + "\n"
            );
        }

        return true;
    }

    private void showHelp() {

        System.out.println();
        System.out.println(PURPLE + BOLD +
                "========== FSQL COMMANDS ==========" + RESET);

        System.out.println(LAVENDER + "HELP       " + WHITE +
                "Show available commands");

        System.out.println(LAVENDER + "VERSION    " + WHITE +
                "Show version information");

        System.out.println(LAVENDER + "STATUS     " + WHITE +
                "Show engine status");

        System.out.println(LAVENDER + "ABOUT      " + WHITE +
                "About FilzaDB");

        System.out.println(LAVENDER + "CLEAR      " + WHITE +
                "Clear terminal");

        System.out.println(LAVENDER + "BANNER     " + WHITE +
                "Display system banner");

        System.out.println(LAVENDER + "TIME       " + WHITE +
                "Show current system time");

        System.out.println(LAVENDER + "SYSINFO    " + WHITE +
                "Show system information");

        System.out.println(LAVENDER + "EXIT       " + WHITE +
                "Shutdown FilzaDB");

        System.out.println(PURPLE +
                "===================================" + RESET);

        System.out.println();
    }

    private void showVersion() {

        System.out.println();

        System.out.println(PURPLE + BOLD +
                "FILZADB VERSION INFORMATION" + RESET);

        System.out.println("FilzaDB        : " + LAVENDER + "v0.1.0" + RESET);
        System.out.println("FSQL Runtime   : " + LAVENDER + "v0.1.0" + RESET);
        System.out.println("Java           : 21");
        System.out.println("Build          : Development");

        System.out.println();
    }

    private void showStatus() {

        System.out.println();

        System.out.println(PURPLE + BOLD +
                "========== ENGINE STATUS ==========" + RESET);

        System.out.println("Engine         : " +
                LAVENDER +
                (engine.isRunning() ? "RUNNING" : "STOPPED") + RESET);

        System.out.println("Query Language : " + WHITE + "FSQL" + RESET);
        System.out.println("Storage        : " + DIM + "Not initialized" + RESET);
        System.out.println("Transactions   : " + DIM + "Not initialized" + RESET);
        System.out.println("Indexes        : " + DIM + "Not initialized" + RESET);

        System.out.println(PURPLE +
                "===================================" + RESET);

        System.out.println();
    }

    private void showAbout() {

        System.out.println();

        System.out.println(PURPLE + BOLD + "ABOUT FILZADB" + RESET);

        System.out.println(WHITE +
                "A custom database engine built from scratch.");

        System.out.println("Powered by Java 21.");
        System.out.println("Query Language: FSQL");
        System.out.println("Created under the Filza project." + RESET);

        System.out.println();
    }

    private void clearScreen() {

        System.out.print("\033[2J\033[H");
    }

    private void showBanner() {

        System.out.println();

        System.out.println(PURPLE + BOLD);
        System.out.println(" _____ _ _                ____  ____  ");
        System.out.println("|  ___(_) |              |  _ \\| __ ) ");
        System.out.println("| |_   _| |_____  ______ | | | |  _ \\ ");
        System.out.println("|  _| | | / __\\ \\/ / ____|| |_| | |_) |");
        System.out.println("|_|   |_|_\\___|\\__/|_____|____/|____/ ");
        System.out.println(RESET);

        System.out.println(LAVENDER +
                "       FILZA DATABASE ENGINE" + RESET);

        System.out.println();
    }

    private void showTime() {

        ZonedDateTime now = ZonedDateTime.now();

        System.out.println();

        System.out.println(PURPLE + BOLD +
                "========== SYSTEM TIME ==========" + RESET);

        System.out.println("Date: " +
                LAVENDER +
                now.format(DateTimeFormatter.ofPattern("dd MMMM yyyy"))
                + RESET);

        System.out.println("Time: " +
                LAVENDER +
                now.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                + RESET);

        System.out.println("Timezone: " +
                WHITE + now.getZone() + RESET);

        System.out.println();
    }


    private void showSystemInfo() {

        Runtime runtime = Runtime.getRuntime();

        System.out.println();

        System.out.println(PURPLE + BOLD +
                "========== FILZADB SYSTEM INFORMATION ==========" + RESET);

        // Application Information
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ APPLICATION ]" + RESET);

        System.out.println("Application Name : " + WHITE + "FilzaDB" + RESET);
        System.out.println("Version          : " + WHITE + "0.1.0" + RESET);
        System.out.println("Query Language   : " + WHITE + "FSQL" + RESET);
        System.out.println("Build            : " + WHITE + "Development" + RESET);

        // Operating System Information
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ OPERATING SYSTEM ]" + RESET);

        System.out.println("OS Name          : " + LAVENDER +
                System.getProperty("os.name") + RESET);

        System.out.println("OS Version       : " + LAVENDER +
                System.getProperty("os.version") + RESET);

        System.out.println("OS Architecture  : " + LAVENDER +
                System.getProperty("os.arch") + RESET);

        System.out.println("Available CPUs   : " + WHITE +
                runtime.availableProcessors() + RESET);

        // Java Runtime Information
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ JAVA RUNTIME ]" + RESET);

        System.out.println("Java Version     : " + WHITE +
                System.getProperty("java.version") + RESET);

        System.out.println("Java Vendor      : " + WHITE +
                System.getProperty("java.vendor") + RESET);

        System.out.println("Java Runtime     : " + WHITE +
                System.getProperty("java.runtime.name") + RESET);

        System.out.println("JVM Version      : " + WHITE +
                System.getProperty("java.vm.version") + RESET);

        System.out.println("JVM Name         : " + WHITE +
                System.getProperty("java.vm.name") + RESET);

        // Memory Information
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ MEMORY INFORMATION ]" + RESET);

        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        long maxMemory = runtime.maxMemory();
        long usedMemory = totalMemory - freeMemory;

        System.out.println("Used Memory      : " + LAVENDER +
                formatMemory(usedMemory) + RESET);

        System.out.println("Free Memory      : " + LAVENDER +
                formatMemory(freeMemory) + RESET);

        System.out.println("Total Memory     : " + LAVENDER +
                formatMemory(totalMemory) + RESET);

        System.out.println("Maximum Memory   : " + LAVENDER +
                formatMemory(maxMemory) + RESET);

        // User Information
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ ENVIRONMENT ]" + RESET);

        System.out.println("User Name        : " + WHITE +
                System.getProperty("user.name") + RESET);

        System.out.println("User Directory   : " + WHITE +
                System.getProperty("user.home") + RESET);

        System.out.println("Working Directory: " + WHITE +
                System.getProperty("user.dir") + RESET);

        System.out.println("File Encoding    : " + WHITE +
                System.getProperty("file.encoding") + RESET);

        System.out.println();
        System.out.println(PURPLE + BOLD +
                "=================================================" + RESET);

        System.out.println();
    }

    private String formatMemory(long bytes) {
        double megabytes = bytes / (1024.0 * 1024.0);
        return String.format("%.2f MB", megabytes);
    }

}

