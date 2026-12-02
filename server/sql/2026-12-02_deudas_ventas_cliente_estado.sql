-- Deudas: _get_ventas_cliente y _get_compras_proveedor (pantalla de cobro /caja/cuotas y estado de cuenta) contaban
-- cuotas anuladas (reprogramar con cuota/editarPlan) y cobros anulados. Solo se agregan los filtros estado > 0.
-- Original: 2026-12-02_deudas_ventas_cliente_estado.orig.sql
CREATE OR REPLACE FUNCTION public._get_compras_proveedor(_key_proveedor character varying)
 RETURNS SETOF character varying
 LANGUAGE plpgsql
AS $function$
DECLARE
    
    
    respuesta character varying;
	s_consulta character varying;

BEGIN

s_consulta :=E' SELECT
				
                json_agg( to_json(sq.*))::json as json 
				FROM (
 SELECT 
 
 cv.*, 
 
 ( SELECT to_json (sq1) FROM ( SELECT ROUND(cvd.cantidad * cvd.precio_unitario * 100) / 100 AS monto, ROUND(cvd.cantidad * cvd.precio_unitario_base * 100) / 100 AS monto_base, cvd.* FROM compra_venta_detalle cvd WHERE cvd.key_compra_venta = cv.key ) sq1 ) AS detalle_items,

   ( SELECT to_json(sq1) 
              FROM (
                    SELECT
 						cv.tipo_cambio,
						COUNT(c.key) AS cantidad,
						cv.descripcion as descripcion,
						cv.observacion as observacion,
                        ROUND(SUM(c.monto_base)::numeric, 2) AS monto_total_base,
                         ROUND(COALESCE(SUM(ca.monto_base),0)::numeric, 2) AS total_amortizado_base,
                        ROUND(COALESCE(SUM(ca.monto_base)/cv.tipo_cambio,0)::numeric, 2) AS total_amortizado,
                        ROUND((SUM(c.monto_base) - COALESCE(SUM(ca.monto_base),0))::numeric, 2) AS saldo_base,
                        ROUND(((SUM(c.monto_base) - COALESCE(SUM(ca.monto_base),0))/cv.tipo_cambio)::numeric, 2) AS saldo,
                        CASE WHEN (SUM(c.monto_base) - COALESCE(SUM(ca.monto_base),0)) = 0 THEN ''Pagado'' WHEN MAX(c.fecha) < CURRENT_DATE THEN ''En mora'' ELSE ''Pendiente'' END AS estado_compra
                    FROM cuota c
                    LEFT JOIN cuota_amortizacion ca ON ca.key_cuota = c.key AND ca.estado > 0
                    WHERE c.estado > 0 AND c.key_compra_venta = cv.key
              ) sq1
            ) AS detalle_items2,
			

( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, ROUND(SUM(coalesce(cuota.monto_amortizado,0) / cv.tipo_cambio )::numeric, 2) AS monto, SUM(coalesce(cuota.monto_amortizado,0)) AS monto_base, COUNT(cuota.key) AS cantidad FROM ( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) AS monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key GROUP BY cuota.key ) cuota WHERE cuota.monto_amortizado > 0 ) sq1 ) AS cuotas_en_amortizacion,
( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, ROUND(  SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))/cv.tipo_cambio)::numeric, 2) as monto, SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))) as monto_base, COUNT(CASE WHEN cuota.fecha_pago IS NULL AND (cuota.fecha::date >= now()::date) THEN 1 END) AS cantidad FROM( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) as monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key and cuota.fecha_pago IS NULL AND cuota.fecha::date >= now()::date group by cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_pendientes,
( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, ROUND(  SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))/cv.tipo_cambio)::numeric, 2) as monto, SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))) as monto_base, COUNT(CASE WHEN cuota.fecha_pago IS NULL AND (cuota.fecha::date < now()::date) THEN 1 END) AS cantidad FROM( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) as monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key and cuota.fecha_pago IS NULL AND cuota.fecha::date < now()::date group by cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_mora,
( SELECT to_json(sq1) FROM ( SELECT SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))) as monto, COUNT(CASE WHEN cuota.fecha_pago IS NULL AND (cuota.fecha::date < now()::date) THEN 1 END) AS cantidad FROM( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) as monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key and cuota.fecha_pago IS NULL AND cuota.fecha::date < now()::date group by cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_mora3,
( SELECT to_json(sq1) FROM ( SELECT SUM((coalesce(cuota.monto_base,0) - coalesce(cuota.monto_amortizado,0))) AS monto, COUNT(cuota.key) AS cantidad FROM ( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) AS monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key AND cuota.fecha_pago IS NULL AND cuota.fecha::date >= now()::date GROUP BY cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_pendientes3,
( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, SUM(cuota.monto_base) AS monto_base, ROUND(SUM(coalesce(cuota.monto,0) / cv.tipo_cambio )::numeric, 2) AS monto, COUNT(cuota.key) AS cantidad FROM cuota WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key ) sq1 ) AS cuotas_total

FROM compra_venta cv
 					WHERE cv.key_proveedor = \''||_key_proveedor||E'\'
					  AND cv.tipo = \'compra\'
					  AND cv.estado > 0
				) sq';
    EXECUTE s_consulta INTO respuesta;
    RETURN NEXT respuesta;
	
END;
$function$
;
CREATE OR REPLACE FUNCTION public._get_ventas_cliente(_key_cliente character varying)
 RETURNS SETOF character varying
 LANGUAGE plpgsql
AS $function$
DECLARE
    
    
    respuesta character varying;
	s_consulta character varying;

BEGIN

s_consulta :=E' SELECT
				
                json_agg( to_json(sq.*))::json as json 
				FROM (
 SELECT 
 
 cv.*, 
 
 ( SELECT to_json (sq1) FROM ( SELECT ROUND(cvd.cantidad * cvd.precio_unitario * 100) / 100 AS monto, ROUND(cvd.cantidad * cvd.precio_unitario_base * 100) / 100 AS monto_base, cvd.* FROM compra_venta_detalle cvd WHERE cvd.key_compra_venta = cv.key ) sq1 ) AS detalle_items,

   ( SELECT to_json(sq1) 
              FROM (
                    SELECT
 						cv.tipo_cambio,
						COUNT(c.key) AS cantidad,
						cv.descripcion as descripcion,
						cv.observacion as observacion,
                        ROUND(SUM(c.monto_base)::numeric, 2) AS monto_total_base,
                         ROUND(COALESCE(SUM(ca.monto_base),0)::numeric, 2) AS total_amortizado_base,
                        ROUND(COALESCE(SUM(ca.monto_base)/cv.tipo_cambio,0)::numeric, 2) AS total_amortizado,
                        ROUND((SUM(c.monto_base) - COALESCE(SUM(ca.monto_base),0))::numeric, 2) AS saldo_base,
                        ROUND(((SUM(c.monto_base) - COALESCE(SUM(ca.monto_base),0))/cv.tipo_cambio)::numeric, 2) AS saldo,
                        CASE WHEN (SUM(c.monto_base) - COALESCE(SUM(ca.monto_base),0)) = 0 THEN ''Pagado'' WHEN MAX(c.fecha) < CURRENT_DATE THEN ''En mora'' ELSE ''Pendiente'' END AS estado_compra
                    FROM cuota c
                    LEFT JOIN cuota_amortizacion ca ON ca.key_cuota = c.key AND ca.estado > 0
                    WHERE c.estado > 0 AND c.key_compra_venta = cv.key
              ) sq1
            ) AS detalle_items2,
			

( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, ROUND(SUM(coalesce(cuota.monto_amortizado,0) / cv.tipo_cambio )::numeric, 2) AS monto, SUM(coalesce(cuota.monto_amortizado,0)) AS monto_base, COUNT(cuota.key) AS cantidad FROM ( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) AS monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key GROUP BY cuota.key ) cuota WHERE cuota.monto_amortizado > 0 ) sq1 ) AS cuotas_en_amortizacion,
( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, ROUND(  SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))/cv.tipo_cambio)::numeric, 2) as monto, SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))) as monto_base, COUNT(CASE WHEN cuota.fecha_pago IS NULL AND (cuota.fecha::date >= now()::date) THEN 1 END) AS cantidad FROM( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) as monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key and cuota.fecha_pago IS NULL AND cuota.fecha::date >= now()::date group by cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_pendientes,
( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, ROUND(  SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))/cv.tipo_cambio)::numeric, 2) as monto, SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))) as monto_base, COUNT(CASE WHEN cuota.fecha_pago IS NULL AND (cuota.fecha::date < now()::date) THEN 1 END) AS cantidad FROM( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) as monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key and cuota.fecha_pago IS NULL AND cuota.fecha::date < now()::date group by cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_mora,
( SELECT to_json(sq1) FROM ( SELECT SUM((coalesce(cuota.monto_base,0)-coalesce(cuota.monto_amortizado,0))) as monto, COUNT(CASE WHEN cuota.fecha_pago IS NULL AND (cuota.fecha::date < now()::date) THEN 1 END) AS cantidad FROM( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) as monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key and cuota.fecha_pago IS NULL AND cuota.fecha::date < now()::date group by cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_mora3,
( SELECT to_json(sq1) FROM ( SELECT SUM((coalesce(cuota.monto_base,0) - coalesce(cuota.monto_amortizado,0))) AS monto, COUNT(cuota.key) AS cantidad FROM ( SELECT cuota.*, SUM(coalesce(cuota_amortizacion.monto,0)) AS monto_amortizado FROM cuota LEFT JOIN cuota_amortizacion ON cuota.key = cuota_amortizacion.key_cuota AND cuota_amortizacion.estado > 0 WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key AND cuota.fecha_pago IS NULL AND cuota.fecha::date >= now()::date GROUP BY cuota.key ) cuota WHERE cuota.monto_base > cuota.monto_amortizado ) sq1 ) AS cuotas_en_pendientes3,
( SELECT to_json(sq1) FROM ( SELECT cv.tipo_cambio, SUM(cuota.monto_base) AS monto_base, ROUND(SUM(coalesce(cuota.monto,0) / cv.tipo_cambio )::numeric, 2) AS monto, COUNT(cuota.key) AS cantidad FROM cuota WHERE cuota.estado > 0 AND cuota.key_compra_venta = cv.key ) sq1 ) AS cuotas_total

FROM compra_venta cv
 					WHERE cv.key_cliente = \''||_key_cliente||E'\'
					  AND cv.tipo = \'venta\'
					  AND cv.estado > 0
				) sq';
    EXECUTE s_consulta INTO respuesta;
    RETURN NEXT respuesta;
	
END;
$function$
;
