package com.google.android.libraries.launcherclient;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import app.lawnchair.FeedBridge;

public class BaseClientService implements ServiceConnection {
    private boolean mConnected;
    private final Context mContext;
    private final int mFlags;
    // Re-evaluated on every connect: right after boot the feed provider may not be
    // resolvable yet, which used to pin the client to the wrong connection type.
    private ServiceConnection mBridge;
    private boolean mUsesBridge;
    private long mLastConnectAttempt;

    BaseClientService(Context context, int flags) {
        mContext = context;
        mFlags = flags;
    }

    public final boolean connect() {
        if (!mConnected) {
            boolean useBridge = FeedBridge.useBridge(mContext);
            if (mBridge == null || useBridge != mUsesBridge) {
                mUsesBridge = useBridge;
                mBridge = useBridge ? new LauncherClientBridge(this, mFlags) : this;
            }
            mLastConnectAttempt = SystemClock.elapsedRealtime();
            try {
                android.content.Intent intent = LauncherClient.getIntent(mContext, useBridge);
                mConnected = mContext.bindService(intent, mBridge, mFlags);
                Log.i("FEED", "bind " + getClass().getSimpleName() + " useBridge=" + useBridge
                        + " pkg=" + intent.getPackage() + " data=" + intent.getData()
                        + " flags=0x" + Integer.toHexString(mFlags) + " -> " + mConnected);
                if (!mConnected) {
                    // A failed bindService still has to be released.
                    safeUnbind();
                }
            } catch (Throwable e) {
                Log.e("LauncherClient", "Unable to connect to overlay service", e);
            }
        }
        return mConnected;
    }

    public final void disconnect() {
        if (mConnected) {
            safeUnbind();
            mConnected = false;
        }
    }

    public final boolean isBound() {
        return mConnected;
    }

    public final long getLastConnectAttempt() {
        return mLastConnectAttempt;
    }

    private void safeUnbind() {
        try {
            mContext.unbindService(mBridge);
        } catch (IllegalArgumentException ignored) {
            // not bound
        }
    }

    /** The binding can never deliver a service again (provider updated, crashed, killed). */
    @Override
    public void onBindingDied(ComponentName name) {
        Log.w("FEED", "onBindingDied " + getClass().getSimpleName() + " " + name);
        disconnect();
        onConnectionLost();
    }

    @Override
    public void onNullBinding(ComponentName name) {
        Log.w("FEED", "onNullBinding " + getClass().getSimpleName() + " " + name);
        disconnect();
        onConnectionLost();
    }

    protected void onConnectionLost() {
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
    }
}
