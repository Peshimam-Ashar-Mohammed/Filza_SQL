package com.filza;

import com.filza.cli.Shell;
import com.filza.engine.DatabaseEngine;

public class Main {

    public static void main(String[] args) {

        DatabaseEngine engine = new DatabaseEngine();

        engine.start();

        Shell shell = new Shell(engine);

        shell.run();

        engine.shutdown();
    }
}
