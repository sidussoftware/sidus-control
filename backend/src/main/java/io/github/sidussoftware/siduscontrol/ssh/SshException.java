package io.github.sidussoftware.siduscontrol.ssh;

/**
 * Why a server's status could not be read. The message is for the owner, and has no raw output;
 * {@link #logMessage} is for the log.
 */
public final class SshException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public enum Reason {
    /** No connection, or no SSH server that answers. */
    UNREACHABLE,
    /** SSH answers, but does not let the panel in. */
    KEY_REJECTED,
    /** The server does not have the host key that was confirmed. */
    HOST_KEY_CHANGED,
    /** The panel got in, but the script stopped with an error or took too long. */
    SCRIPT_FAILED,
    /** The answer is not a valid status. */
    INVALID_RESPONSE
  }

  private final Reason reason;
  private final String details;

  public SshException(Reason reason, String message) {
    this(reason, message, null);
  }

  /**
   * @param details for the log, on one line and without control characters
   */
  public SshException(Reason reason, String message, String details) {
    super(message);
    this.reason = reason;
    this.details = details;
  }

  public String logMessage() {
    return details == null ? getMessage() : getMessage() + ": " + details;
  }

  public Reason reason() {
    return reason;
  }
}
