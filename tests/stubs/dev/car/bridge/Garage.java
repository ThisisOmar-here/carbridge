package dev.car.bridge;
/** Desktop test stand-in. The real class stores the choice in Android preferences. */
final class Garage {
    static int published,detected;
    static void publish(android.content.Context c){published++;}
    static void detect(android.content.Context c){detected++;}
}
