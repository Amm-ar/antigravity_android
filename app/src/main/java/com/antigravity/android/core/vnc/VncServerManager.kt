package com.antigravity.android.core.vnc

import com.antigravity.android.core.ContainerConfig

/**
 * Connection state of the embedded VNC desktop session.
 */
enum class VncConnectionState(val label: String) {
    STOPPED("Desktop Stopped"),
    STARTING("Starting Openbox + VNC…"),
    CONNECTED("Connected"),
    ERROR("Connection Error"),
}

/**
 * Generates commands to install, start, and stop an Openbox + TigerVNC (`Xvnc`) session
 * inside the configured Linux container.
 */
object VncServerManager {

    /**
     * Command to install Openbox and TigerVNC using the container's distribution profile.
     */
    fun buildInstallCommand(config: ContainerConfig): String {
        return config.distroProfile.openboxVncInstallCommand
    }

    /**
     * Command to start `Xvnc` on [ContainerConfig.display] and launch Openbox.
     */
    fun buildStartSessionCommand(config: ContainerConfig): String {
        val display = config.display
        val port = config.vncPort
        val geometry = config.vncResolution
        return listOf(
            "Xvnc $display -rfbport $port -geometry $geometry -depth 24 -SecurityTypes None -localhost yes -AlwaysShared -AcceptSetDesktopSize=1 &",
            "sleep 1",
            "DISPLAY=$display dbus-run-session openbox-session &",
        ).joinToString(" ")
    }

    /**
     * Command to stop the running `Xvnc` and Openbox session.
     */
    fun buildStopSessionCommand(config: ContainerConfig): String {
        return "pkill -f 'Xvnc ${config.display}' || true; pkill -f openbox-session || true"
    }

    /**
     * Builds a `vnc://` URI suitable for opening in an external VNC viewer as a fallback.
     */
    fun buildVncUri(host: String = "127.0.0.1", port: Int = 5901): String {
        return "vnc://$host:$port"
    }
}
