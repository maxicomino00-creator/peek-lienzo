# peek-lienzo

Lienzo para el efecto peek. El espectador escribe o dibuja con el dedo, en la tablet.
Al terminar cada trazo la app guarda sola una imagen de 320x302, recortada a lo escrito.
Ese tamano es el de la esfera del Amazfit Stratos 3.

Sin texto, sin botones y sin avisos en la pantalla de la tablet.

## Contenido

- `peek/tablet/` - app de tablet (Android 5.0 o superior). Java, sin librerias externas.
- `peek/pc/lienzo.html` - la misma idea en el navegador, para probar en el PC.
- `.github/workflows/apk.yml` - compila el APK y lo publica.

## Probar en el PC

1. Descarga el ZIP del repositorio: boton verde `Code` > `Download ZIP`.
2. Descomprime y abre `peek/pc/lienzo.html` con doble clic.
3. Dibuja con el raton. Pulsa `Enter` para guardar `note.png`. `Supr` o `Esc` borra.

`+` y `-` cambian el grosor del trazo.

## Instalar en la tablet

Necesita Android 5.0 o superior y el cable USB.

1. Baja el APK, sin cuenta y sin login:

   https://github.com/maxicomino00-creator/peek-lienzo/releases/latest/download/app-debug.apk

2. Con la tablet conectada y la depuracion USB activada:

```
adb install -r app-debug.apk
```

Tambien puedes bajarlo desde la pestana `Releases` o compilarlo con Android Studio
(abre la carpeta `peek/tablet` y pulsa Run).

## Donde queda la imagen

```
/sdcard/Android/data/com.peek.wristpad/files/note.png
```

Ver el tiempo de cada guardado:

```
adb logcat -s PeekPad
```

En Android 11 o superior `adb pull` puede decir `Permission denied` sobre esa carpeta.
Entonces usa:

```
adb exec-out run-as com.peek.wristpad cat /sdcard/Android/data/com.peek.wristpad/files/note.png > note.png
```

## Gestos en la tablet

| Gesto | Accion |
|---|---|
| Un dedo | Dibujar |
| Dos dedos quietos, entre 0,06 y 0,9 s | Borrar todo |

## Falta

Enviar la imagen al reloj. Todavia no esta hecho.
