package com.example.streitpatience;

import android.os.Parcel;

/**
 * Nur für lokale JVM-Unit-Tests (Issue #20): kapselt den Parcel-Roundtrip.
 *
 * Der Aufruf muss in Java erfolgen: Kotlin (K1) kann den hier verwendeten
 * android.os.Parcel des Test-Source-Sets bei inkrementeller Kompilierung
 * nicht zuverlässig vom Stub des mockable android.jar unterscheiden
 * ("Cannot access class"). Java löst Typen nur über den FQ-Namen, daher
 * ist dieser Helper robust. Die eigentlichen Feld-Prüfungen des
 * Roundtrips liegen in GameTest.testParcelableRoundtrip_...
 */
public final class ParcelTestHelper {

    private ParcelTestHelper() {
        // Nur statische Nutzung.
    }

    /**
     * Schreibt den Spielzustand wie MainActivity.onSaveInstanceState()
     * (writeToParcel) in einen Parcel und liest ihn wie
     * onRestoreInstanceState() (Game.CREATOR.createFromParcel) wieder ein.
     */
    public static Game roundtrip(Game game) {
        Parcel parcel = Parcel.obtain();
        game.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Game restored = Game.CREATOR.createFromParcel(parcel);
        parcel.recycle();
        return restored;
    }
}
