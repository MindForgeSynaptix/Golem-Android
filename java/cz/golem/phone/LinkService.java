package cz.golem.phone;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

/** Drží spojení i po odchodu z aplikace, aby telefon dal vědět, že Golem skončil nebo se ptá. */
public final class LinkService extends Service {
    private App app;

    @Override
    public void onCreate() {
        super.onCreate();
        app = (App) getApplication();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        startForeground(App.ID_LINK, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (Pairing.load(this) == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        app.serviceRuns(() -> getSystemService(NotificationManager.class).notify(App.ID_LINK, notification()));
        app.ensureOpen();
        return START_STICKY;
    }

    private Notification notification() {
        return new Notification.Builder(this, App.CH_LINK)
                .setSmallIcon(R.drawable.status)
                .setColor(0xff62b0ff)
                .setContentTitle(app.linkText())
                .setContentIntent(app.openIntent(null))
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }

    @Override
    public void onDestroy() {
        app.serviceRuns(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
