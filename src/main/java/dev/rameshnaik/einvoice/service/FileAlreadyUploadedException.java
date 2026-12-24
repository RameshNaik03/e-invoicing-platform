package dev.rameshnaik.einvoice.service;

public class FileAlreadyUploadedException extends RuntimeException {
    public FileAlreadyUploadedException() {
        super("This exact file was already uploaded.");
    }
}
