-- Deudas: _get_cuotas_compras (popup de pago de cuotas) mostraba cuotas y cobros anulados. Solo se agregan los
-- filtros estado > 0. Original: 2026-12-02_deudas_cuotas_compras_estado.orig.sql
CREATE OR REPLACE FUNCTION public._get_cuotas_compras(_key_compra_venta character varying)
 RETURNS SETOF character varying
 LANGUAGE plpgsql
AS $function$
DECLARE
    respuesta character varying;
BEGIN

    EXECUTE '
        SELECT json_agg(to_json(sq.*)) AS resultado
        FROM (
            SELECT
                -- ----------- IDENTIFICADORES -----------
                c.key,
                c.key AS key_cuota,
                c.key_compra_venta,
                cv.key_moneda,
                c.codigo::int AS numero,

                -- ----------- DESCRIPCIONES -----------
                cv.descripcion AS descripcion_compra,
                c.descripcion AS descripcion_cuota,
                
				c.descripcion AS descripcion,
				
                c.observacion AS observacion_cuota,
                cvd.descripcion AS descripcion_detalle,

                -- ----------- FECHAS -----------
                c.fecha AS vencimiento,
                (c.fecha - INTERVAL ''1 day'') AS fecha_pago,
                c.fecha_on AS fecha_cuota,
                cv.fecha_on AS fecha_compra,

                -- ----------- USUARIO -----------
                c.key_usuario AS key_encargado,

                -- ----------- CANTIDADES Y PRECIOS -----------
                cvd.cantidad,
                ROUND(cvd.precio_unitario::numeric, 2) AS precio_unitario,
                ROUND(cvd.precio_unitario_base::numeric, 2) AS precio_unitario_base,

                -- ----------- MONTOS (DETALLE) -----------
                ROUND((cvd.cantidad * cvd.precio_unitario)::numeric, 2) AS monto,
                ROUND((cvd.cantidad * cvd.precio_unitario_base)::numeric, 2) AS monto_base,

                -- ----------- MONTO DE LA CUOTA (ORIGINAL) -----------
                ROUND((c.monto_base / cv.tipo_cambio)::numeric, 2) AS monto_cuota,
                ROUND(c.monto_base::numeric, 2) AS monto_cuota_base,

                -- ----------- MONTO TOTAL COMPRA (HEREDADO) -----------
                ROUND(c.monto::numeric, 2) AS monto_total,
                ROUND(c.monto_base::numeric, 2) AS monto_total_base,

                -- ----------- TIPO DE CAMBIO -----------
                cv.tipo_cambio,

                -- ----------- PAGOS SUMADOS -----------
                ROUND(COALESCE(SUM(ca.monto_base), 0)::numeric, 2) AS total_amortizado_base,
                ROUND(COALESCE(SUM(ca.monto_base), 0)::numeric, 2) AS pago_base,
                ROUND(COALESCE(SUM(ca.monto_base) / cv.tipo_cambio, 0)::numeric, 2) AS pago,

                -- ----------- SALDOS -----------
                ROUND((cvd.cantidad * cvd.precio_unitario_base - COALESCE(SUM(ca.monto_base), 0))::numeric, 2) AS saldo_base,



  				ROUND(SUM((coalesce(c.monto_base,0)-coalesce(ca.monto_base,0))/cv.tipo_cambio)::numeric, 2) as saldo2,  

  				ROUND(SUM((coalesce(c.monto_base,0)-coalesce(c.total_amortizado,0))/cv.tipo_cambio)::numeric, 2) as saldo3,  

				  
                ROUND((cvd.cantidad * cvd.precio_unitario - COALESCE(SUM(ca.monto_base) / cv.tipo_cambio, 0))::numeric, 2) AS saldo,
 
 










  
 	
	-- ROUND(SUM((coalesce(cuota.monto_base,0) - coalesce(cuota.monto_amortizado,0)) / cv.tipo_cambio)::numeric, 2) AS monto,
 	
--	COUNT(*) AS cantidad FROM ( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) AS monto_amortizado 
	
 

                -- ----------- ESTADO GENERAL DE LA CUOTA -----------
                CASE 
                    WHEN ROUND((cvd.cantidad * cvd.precio_unitario - 
                                COALESCE(SUM(ca.monto_base) / cv.tipo_cambio, 0))::numeric, 2) = 0 
                        THEN ''Pagado''
                    ELSE ''Pendiente''
                END AS estado,

                -- ----------- SUB ESTADO (VENCIDO / PENDIENTE / PAGADO) -----------
                CASE 
                    WHEN ROUND((cvd.cantidad * cvd.precio_unitario - 
                                COALESCE(SUM(ca.monto_base) / cv.tipo_cambio, 0))::numeric, 2) = 0 
                        THEN ''Pagado''
                    WHEN EXTRACT(MONTH FROM c.fecha) = EXTRACT(MONTH FROM CURRENT_DATE)
                     AND EXTRACT(YEAR  FROM c.fecha) = EXTRACT(YEAR FROM CURRENT_DATE)
                        THEN ''Pendiente''
                    ELSE ''Vencido''
                END AS sub_estado_cuota,

                -- ----------- DETALLE COMPLETO DE PAGOS -----------
                COALESCE(
                    json_agg(
                        json_build_object(
                            ''key_amortizacion'', ca.key,
                            ''fecha'', ca.fecha_on,
                            ''pago_base'', ROUND(ca.monto_base::numeric, 2),
                            ''pago'', ROUND((ca.monto_base / cv.tipo_cambio)::numeric, 2),
                            ''observacion'', ca.observacion,
                            ''key_usuario'', ca.key_usuario,
                            ''estado_pago'',
                                CASE 
                                    WHEN ca.monto_base > 0 THEN ''Procesado''
                                    ELSE ''Anulado''
                                END
                        )
                    ) FILTER (WHERE ca.key IS NOT NULL),
                    ''[]''
                ) AS detalle_pagos

            FROM cuota c
            LEFT JOIN cuota_amortizacion ca ON ca.key_cuota = c.key AND ca.estado > 0
            JOIN compra_venta cv ON cv.key = c.key_compra_venta
            JOIN compra_venta_detalle cvd ON cvd.key_compra_venta = cv.key

 			
  WHERE c.estado > 0 AND c.key_compra_venta = ''' || _key_compra_venta || '''
  
             GROUP BY 
                c.key, cv.tipo_cambio, cv.descripcion, cvd.descripcion, cvd.cantidad,
                cvd.precio_unitario, cvd.precio_unitario_base,
                c.monto_base, c.monto, c.fecha, c.fecha_on, cv.fecha_on,
                cv.key_moneda, c.codigo, c.observacion, c.key_usuario
        ) sq;
    ' INTO respuesta;

    RETURN NEXT respuesta;
END;
$function$
;
