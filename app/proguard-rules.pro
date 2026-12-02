# BLE (BluetoothGattCallback), NSD-слухачі та java.net.Socket — це класи фреймворку:
# R8 не перейменовує перевизначені методи фреймворку, окремі keep-правила не потрібні.
# Зберігаємо атрибути для зрозумілих стек-трейсів.
-keepattributes SourceFile,LineNumberTable,*Annotation*
-renamesourcefileattribute SourceFile

# EncryptedSharedPreferences (Tink) тягне необов'язкові анотації.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn com.google.crypto.tink.**
-keep class com.google.crypto.tink.** { *; }
