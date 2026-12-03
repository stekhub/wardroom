/**
 * The desktop mode of the Windows app (ADR 0036, spec 026): the switch, the local web server, the window, the icon in
 * the notification area and "Start with Windows". For Windows only; an app for another system would need its own
 * parts. Other modules do not depend on it.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Windows app")
package io.github.stekhub.wardroom.windows;
