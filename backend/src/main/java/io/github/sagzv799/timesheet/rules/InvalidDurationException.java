package io.github.sagzv799.timesheet.rules;

/** A duration the user typed that can't be used. The message is written to be shown to them. */
public class InvalidDurationException extends IllegalArgumentException {

    public InvalidDurationException(String message) {
        super(message);
    }
}
