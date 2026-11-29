# ORION — navegación, ajustes y catálogo de voces

## Navegación principal

La pantalla inicial es Contactos: presenta ORION Principal y los co-workers creados por el usuario. Desde cada ficha se abre la pantalla de llamada/conversación del asistente seleccionado.

La navegación superior se ha reducido a cinco destinos:
- Contactos
- Teléfono
- Tareas
- Más
- Ajustes

El hub Más agrupa Conversaciones, Memoria, Conectores y Laboratorio/diagnóstico para evitar una barra principal saturada.

## Criterios de simplificación visual (fase actual)
- Mantener la pantalla inicial de Contactos/agenda y el flujo de llamada a ORION sin rediseñarlos en esta fase.
- No alterar identificación del contacto, confirmación previa a la llamada, permisos, cancelación ni fallback al marcador nativo.
- Simplificar las pantallas secundarias mediante grupos funcionales, filas de navegación compactas, jerarquía tipográfica clara y desplazamiento vertical en pantallas pequeñas.
- Mantener el tema oscuro navy/cian, contraste legible, objetivos táctiles accesibles y todos los destinos funcionales.
- No eliminar funciones para reducir complejidad visual; priorizar agrupación, etiquetas breves y revelación progresiva.

La primera aplicación de estos criterios es el hub «Más»: dos grupos («Tu espacio» y «Herramientas») con filas de navegación compactas para Conversaciones, Memoria, Conectores, herramientas telefónicas y Laboratorio.

## Pantalla de llamada

La llamada es una sesión de voz dentro de ORION, representada con una interfaz de llamada. No es una llamada celular ni permite escuchar el audio de llamadas telefónicas normales.

Controles disponibles:
- Iniciar/finalizar sesión.
- Silenciar y reactivar el micrófono.
- Activar/desactivar altavoz.
- Interrumpir la locución cuando ORION está hablando o procesando.
- Enrutamiento automático a auriculares con cable o Bluetooth cuando están disponibles.
- Indicador de presencia/actividad de voz, duración, conversación y controles de sesión.

La preferencia de altavoz se guarda localmente y se aplica al iniciar sesiones futuras. Android y el dispositivo pueden limitar los dispositivos de audio disponibles.

## Ajustes

La pantalla de Ajustes permite:
- Elegir la voz instalada.
- Cambiar el nombre, personalidad, tono y formalidad del asistente.
- Activar/desactivar la memoria personal.
- Consultar el estado de los modelos y abrir el laboratorio de diagnóstico.

La identidad y la memoria se guardan mediante las estructuras locales existentes; la voz elegida y la preferencia de altavoz se guardan en preferencias privadas de la aplicación.

## Catálogo de voces

Voces incluidas en el paquete inicial:
- Sharvard femenina.
- Sharvard masculina.

Paquetes opcionales en el catálogo, descargados únicamente al pulsar Descargar:
- DaveFX (es_ES, Piper Medium).
- Miro (es_ES, Piper High).
- CarlFM (es_ES, Piper x_low).

Los paquetes opcionales se instalan en directorios privados separados. La voz actual no cambia al finalizar la descarga: el usuario debe pulsar Elegir. El motor libera y vuelve a cargar el modelo cuando cambia entre paquetes de voz.

La descarga utiliza el descargador reanudable de ORION, progreso visible, extracción controlada, validación de presencia/tamaño del ONNX, tokens y datos espeak, y sustitución de directorio con recuperación de respaldo. No se fija un tamaño de descarga porque depende del activo remoto y del servidor. Los paquetes oficiales de sherpa-onnx no publican un SHA-256 verificable en el catálogo usado; la instalación valida estructura y archivos, pero no debe describirse como verificación criptográfica de origen.

Referencias de modelos:
- sherpa-onnx mantiene los modelos Piper es_ES DaveFX, GLaDOS, Miro, Sharvard y CarlFM en su catálogo de modelos y scripts de empaquetado.
- Los archivos de voz se distribuyen en los releases oficiales de sherpa-onnx bajo la etiqueta `tts-models`.

## Pendiente de validación

El código y la navegación están incorporados, pero no se ha ejecutado todavía una compilación completa ni una prueba en el Samsung. Antes de declarar esta fase cerrada hay que compilar y corregir posibles incompatibilidades de API/Compose, validar descargas reales de cada paquete, cambiar de voz con el motor cargado y probar rutas de audio en el dispositivo.


## Simplificación de Ajustes y Más (2026-11-29)

La pantalla Ajustes presenta primero las opciones de uso cotidiano:
- Voz de ORION.
- Personalidad, nombre y formalidad.
- Memoria personal.

Las opciones técnicas y de mantenimiento se agrupan bajo el control plegable «Ajustes avanzados»: motor neuronal remoto, perfiles de modelos, planes y ejecuciones, revisión de conocimiento, búsqueda semántica, configuración multimedia, alarmas exactas, mantenimiento y diagnóstico. Las opciones existentes se conservan; solo cambia su jerarquía y visibilidad inicial.

La pantalla Más se limita a destinos con etiquetas breves: Conversaciones, Memoria, Conectores, Contactos y llamadas, y Laboratorio y diagnóstico. Se eliminan subtítulos persistentes y explicaciones redundantes de la navegación. Los estados operativos, errores, permisos y confirmaciones necesarios permanecen visibles donde se ejecutan las acciones.


## Preset de voz con ritmo pausado (2026-11-29)

Se añade «Estilo Rajoy · voz genérica» al selector básico de voz. Reutiliza el speaker masculino español Sharvard ya incluido y aplica una velocidad de síntesis de 0,88x. No incorpora una grabación, modelo clonado ni reproducción de la voz real de Mariano Rajoy; el nombre identifica únicamente el estilo de ritmo solicitado. No requiere descarga adicional y conserva la selección mediante la preferencia de voz existente.

La selección de velocidad queda acotada en el motor TTS (0,75x–1,25x) para impedir valores fuera del rango previsto. La voz comparte el modelo base con Sharvard masculina, por lo que cambiar entre ambas no fuerza una descarga ni una recarga innecesaria del modelo.
