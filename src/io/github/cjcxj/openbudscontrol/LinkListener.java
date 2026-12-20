package io.github.cjcxj.openbudscontrol;

/**
 * Transport-agnostic link callbacks shared by the BLE and SPP implementations.
 *
 * Callbacks can be invoked from whichever thread the transport uses (GATT
 * binder thread, main handler, reader thread, writer thread). The Activity is
 * responsible for forwarding them to the UI thread before touching views.
 */
public interface LinkListener {
    /** Called once per successful connection once the channel is fully usable. */
    void onReady(String transport);

    /** Raw bytes exactly as received; the array is owned by the caller. */
    void onData(byte[] data);

    /** Called once when an established or in-progress session ends. */
    void onDisconnected(String reason);

    /** Non-fatal progress/warning information. */
    void onStatus(String message);

    /** Recoverable or fatal error information. */
    void onError(String message);
}
