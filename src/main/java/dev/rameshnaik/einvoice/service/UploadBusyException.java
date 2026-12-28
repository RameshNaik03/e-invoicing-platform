package dev.rameshnaik.einvoice.service;

/** The file was not read because others are being read right now. Nothing is wrong with the file. */
public class UploadBusyException extends RuntimeException {

    public UploadBusyException() {
        super("The server is busy reading other files. Please try again in a moment.");
    }
}
