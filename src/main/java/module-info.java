module com.linuxiso {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;
    requires java.prefs;
    requires org.jsoup;

    opens com.linuxiso to javafx.fxml;
    opens com.linuxiso.ui to javafx.fxml;

    exports com.linuxiso;
    exports com.linuxiso.model;
}
