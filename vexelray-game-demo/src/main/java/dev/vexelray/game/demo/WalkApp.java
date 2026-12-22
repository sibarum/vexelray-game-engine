package dev.vexelray.game.demo;

import dev.vexelray.framework.api.VexelApp;
import dev.vexelray.framework.automation.AutomationStarter;

/** {@link Walk}'s facts and the driving socket. */
@VexelApp(name = Walk.APP, title = Walk.TITLE, width = Walk.W, height = Walk.H, starters = AutomationStarter.class)
final class WalkApp {

    private WalkApp() {
    }
}
