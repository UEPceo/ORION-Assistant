# Feedback explícito y automejora local

- Transcript ofrece valoración útil/no útil por respuesta. Valoración repetida del mismo turno sustituye el registro existente.
- En respuestas no útiles se muestran motivos estructurados opcionales: inexactitud, contexto, longitud, brevedad, lentitud u otro. No hay campo de texto libre.
- Se clasifica localmente la petición precedente y se guarda únicamente la categoría, ID de turno, valoración, marca temporal, duración y razón estructurada.
- Retención de hasta 100 registros y 30 días. El borrado está disponible mediante la API clear(); control UI de borrado pendiente.
- Feedback representa utilidad percibida, no exactitud ni causalidad. Sin entrenamiento de pesos ni cambios automáticos.
