"""Definición de los íconos (viewBox 24x24). Cada ícono es una lista de (modo, path):
   'S' = trazo (sin relleno), 'F' = relleno. Se generan SVG (vista previa) y
   VectorDrawable de Android desde esta misma fuente."""

LAMP = 'M19 5 A7 7 0 0 0 19 19 Z'           # faro: semicírculo con la parte curva hacia la izquierda

ICONS = {
    'ic_engine': [
        ('S', 'M6.5 9.5 H17 V18 H6.5 Z'),               # bloque
        ('S', 'M9 9.5 V6.5 H14.5 V9.5'),                # múltiple de admisión
        ('S', 'M6.5 12 H4 V16 H6.5'),                   # polea
        ('S', 'M17 12 H20 V17 H17'),                    # escape
        ('S', 'M10 12.5 H13.5'),
    ],
    'ic_lights_off': [
        ('S', LAMP),
    ],
    'ic_lights_position': [
        ('S', LAMP),
        ('S', 'M8.5 9.5 H3.5 M8.5 14.5 H3.5'),
    ],
    'ic_lights_low': [
        ('S', LAMP),
        ('S', 'M9 8 L3.5 10 M9 12 L3.5 14 M9 16 L3.5 18'),
    ],
    'ic_lights_high': [
        ('S', LAMP),
        ('S', 'M9 8 H3.5 M9 12 H3.5 M9 16 H3.5'),
    ],
    'ic_hazard': [
        ('S', 'M12 3.5 L21.5 20 H2.5 Z'),
        ('S', 'M12 9.5 L16 16.5 H8 Z'),
    ],
    'ic_belt': [
        ('S', 'M6.8 5.5 a2.2 2.2 0 1 0 4.4 0 a2.2 2.2 0 1 0 -4.4 0'),   # cabeza
        ('S', 'M9 9.5 V15.5 H14 V20.5'),                                  # torso y piernas
        ('S', 'M5 8 L13 16'),                                             # cinturón
    ],
    'ic_handbrake': [
        ('S', 'M6.5 5 C3 8.5 3 15.5 6.5 19'),
        ('S', 'M17.5 5 C21 8.5 21 15.5 17.5 19'),
        ('S', 'M6 12 a6 6 0 1 0 12 0 a6 6 0 1 0 -12 0'),
        ('S', 'M10.5 16 V8.5 H12.8 A2.2 2.2 0 0 1 12.8 12.9 H10.5'),
    ],
    'ic_brake': [
        ('S', 'M6.5 5 C3 8.5 3 15.5 6.5 19'),
        ('S', 'M17.5 5 C21 8.5 21 15.5 17.5 19'),
        ('S', 'M6 12 a6 6 0 1 0 12 0 a6 6 0 1 0 -12 0'),
        ('S', 'M12 8.2 V12.4 M12 15.4 V15.5'),
    ],
    'ic_wipers': [
        ('S', 'M2.8 19 L5.6 6 H18.4 L21.2 19 Z'),       # parabrisas
        ('S', 'M12 16.5 L6.8 8.5'),                      # brazo / escobilla
        ('S', 'M12 16.5 V16.6'),                         # pivote
        ('S', 'M13.5 11.5 A5 5 0 0 0 10.9 8.4'),         # barrido
    ],
    'ic_cruise': [
        ('S', 'M4.5 17.5 A8.5 8.5 0 1 1 19.5 17.5'),
        ('S', 'M12 13 L16.5 8.5'),
        ('S', 'M12 13 V13.1'),
        ('S', 'M12 5.5 V7'),
    ],
    'ic_door': [
        ('S', 'M5 3.5 H14.5 V20.5 H5 Z'),
        ('S', 'M11.5 12 H12.5'),
        ('S', 'M17 12 H22.5 M20 9.5 L22.5 12 L20 14.5'),
    ],
    'ic_horn': [
        ('S', 'M4 9.5 H7.5 L12.5 5.5 V18.5 L7.5 14.5 H4 Z'),
        ('S', 'M15.5 9 A4.5 4.5 0 0 1 15.5 15'),
        ('S', 'M18.5 6.5 A8 8 0 0 1 18.5 17.5'),
    ],
    'ic_lock_closed': [
        ('S', 'M6 11 H18 V20 H6 Z'),
        ('S', 'M8.5 11 V8 A3.5 3.5 0 0 1 15.5 8 V11'),
        ('S', 'M12 14.5 V16.5'),
    ],
    'ic_lock_open': [
        ('S', 'M6 11 H18 V20 H6 Z'),
        ('S', 'M8.5 11 V8 A3.5 3.5 0 0 1 14.8 6.2'),
        ('S', 'M12 14.5 V16.5'),
    ],
    'ic_throttle': [
        ('S', 'M8.5 3.5 H15.5 L17.5 20.5 H6.5 Z'),
        ('S', 'M8.8 8.5 H15.2 M8.3 12.5 H15.7 M7.8 16.5 H16.2'),
    ],
}

STROKE = 1.9

def svg(name, color='#FFFFFF', size=96, bg=None):
    parts = []
    for mode, d in ICONS[name]:
        if mode == 'S':
            parts.append(f'<path d="{d}" fill="none" stroke="{color}" stroke-width="{STROKE}" stroke-linecap="round" stroke-linejoin="round"/>')
        else:
            parts.append(f'<path d="{d}" fill="{color}"/>')
    rect = f'<rect width="24" height="24" fill="{bg}"/>' if bg else ''
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="{size}" height="{size}">{rect}{"".join(parts)}</svg>'

def android_xml(name):
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- Ícono propio del proyecto (dibujado a mano). Se tiñe desde Compose con el parámetro tint. -->',
             '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
             '    android:width="24dp"',
             '    android:height="24dp"',
             '    android:viewportWidth="24"',
             '    android:viewportHeight="24">']
    for mode, d in ICONS[name]:
        if mode == 'S':
            lines += ['    <path',
                      '        android:fillColor="#00000000"',
                      f'        android:pathData="{d}"',
                      '        android:strokeColor="#FFFFFFFF"',
                      '        android:strokeLineCap="round"',
                      '        android:strokeLineJoin="round"',
                      f'        android:strokeWidth="{STROKE}" />']
        else:
            lines += ['    <path',
                      '        android:fillColor="#FFFFFFFF"',
                      f'        android:pathData="{d}" />']
    lines.append('</vector>')
    return '\n'.join(lines) + '\n'


if __name__ == '__main__':
    # Regenera los VectorDrawable:  python3 tools/icons.py
    import os
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'res', 'drawable')
    for icon_name in ICONS:
        with open(os.path.join(out, icon_name + '.xml'), 'w', encoding='utf-8') as f:
            f.write(android_xml(icon_name))
    print('Generados %d iconos en %s' % (len(ICONS), os.path.normpath(out)))
