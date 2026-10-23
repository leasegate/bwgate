package leasegate.bwgate;

/// Starts VaultWindowTrial from the class path (JavaFX refuses an Application subclass as the main class there).
public class VaultWindowTrialMain {
    public static void main(String[] args) { javafx.application.Application.launch(VaultWindowTrial.class, args); }
}
