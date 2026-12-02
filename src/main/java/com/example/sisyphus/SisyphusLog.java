package com.example.sisyphus;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.logging.Logger;

// Writes every punishment, reset, and release to sisyphus.log in the plugin folder
public class SisyphusLog {

    private final File file;
    private final Logger logger;
    private final SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    public SisyphusLog(File dataFolder, Logger logger) {
        dataFolder.mkdirs();
        this.file = new File(dataFolder, "sisyphus.log");
        this.logger = logger;
    }

    public synchronized void write(String line) {
        String stamped = "[" + format.format(new Date()) + "] " + line;
        logger.info(stamped);
        try (PrintWriter out = new PrintWriter(new FileWriter(file, true))) {
            out.println(stamped);
        } catch (IOException e) {
            logger.severe("Could not write sisyphus.log: " + e.getMessage());
        }
    }
}