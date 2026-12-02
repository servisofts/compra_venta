package Component.CompraVenta_Components;

import org.json.JSONArray;
import org.json.JSONObject;

import Component.Descuento;
import Contabilidad.ContaHook;
import Servisofts.SUtil;
import Servisofts.SocketCliente.SocketCliente;
import Util.ConectInstance;
import Util.InventarioHook;
import Servisofts.Server.SSSAbstract.SSSessionAbstract;

public class CompraVentaCaja {

    public CompraVentaCaja(JSONObject obj, SSSessionAbstract session, String tipo) {
        ConectInstance conectInstance = null;
        try {
            conectInstance = new ConectInstance();
            conectInstance.Transacction();

            JSONObject data = obj.getJSONObject("data");
            JSONObject caja = obj.getJSONObject("data").getJSONObject("caja");
            JSONArray detalle = obj.getJSONObject("data").getJSONArray("detalle");

            JSONObject moneda = ContaHook.getMoneda(caja.getString("key_empresa"), data.getString("key_moneda"));

            double totalDescuento = 0;

            JSONArray descuentosObj = data.optJSONArray("descuentos");
            if (descuentosObj != null && descuentosObj.length() > 0) {
                JSONObject descuentos = Descuento.getAll(caja.getString("key_empresa"));
                for (int i = 0; i < descuentosObj.length(); i++) {
                    String key_descuento = descuentosObj.getJSONObject(i).optString("key");
                    if (!descuentos.has(key_descuento)) {
                        throw new Exception("El descuento con key " + key_descuento + " no existe");
                    }
                    double porcentaje = descuentos.getJSONObject(key_descuento).getDouble("porcentaje");
                    String key_cuenta_contable = descuentos.getJSONObject(key_descuento)
                            .getString("key_cuenta_contable");
                    totalDescuento += porcentaje;

                    descuentosObj.getJSONObject(i).put("key_cuenta_contable", key_cuenta_contable);
                    descuentosObj.getJSONObject(i).put("porcentaje", porcentaje);
                }
            }

            if (totalDescuento > 100) {
                throw new Exception("El descuento no puede ser mayor al 100%");
            }

            JSONObject compraVenta = new JSONObject();
            compraVenta.put("key", data.getString("key_compra_venta"));
            compraVenta.put("estado", 1);
            // Carga histórica (sync con Calistenia): la venta va con la fecha contable del mes que se está cargando.
            String fechaContable = data.optString("fecha_contable", "");
            compraVenta.put("fecha_on", fechaContable.matches("\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}.*") ? fechaContable.replace(' ', 'T') : SUtil.now());
            compraVenta.put("key_usuario", data.getString("key_usuario"));
            compraVenta.put("descripcion", data.getString("descripcion"));
            compraVenta.put("observacion", data.optString("observacion"));
            // compraVenta.put("state", tipo.equals("compra") ? "comprado" : "vendido");
            compraVenta.put("state", tipo == "compra" ? "comprado" : "vendido");

            // compraVenta.put("state", tipo.equals("compra") ? "comprado" : "vendido");
            compraVenta.put("tipo", tipo);
            compraVenta.put("tipo_pago", data.getString("tipo_pago"));
            compraVenta.put("key_proveedor", data.optString("key_proveedor"));
            compraVenta.put("key_cliente", data.optString("key_cliente"));
            compraVenta.put("key_empresa", caja.getString("key_empresa"));
            compraVenta.put("key_sucursal", caja.getString("key_sucursal"));
            compraVenta.put("key_caja", caja.getString("key"));
            compraVenta.put("key_almacen", data.getString("key_almacen"));
            compraVenta.put("key_moneda", moneda.getString("key"));
            compraVenta.put("tipo_cambio", moneda.getDouble("tipo_cambio"));

            compraVenta.put("facturar", data.getBoolean("facturar"));
            compraVenta.put("factura", data.optJSONObject("factura"));

            if (data.has("cliente")) {
                JSONObject data_extra = new JSONObject();
                data_extra.put("razon_social", data.optJSONObject("cliente").optString("razon_social"));
                data_extra.put("nit", data.optJSONObject("cliente").optString("nit"));
                compraVenta.put("cliente", data_extra);
            }

            conectInstance.insertObject("compra_venta", compraVenta);

            data.put("compra_venta", compraVenta);

            JSONArray compraVentaDescuentos = new JSONArray();

            if (descuentosObj != null) {
                for (int i = 0; i < descuentosObj.length(); i++) {
                    String key_descuento = descuentosObj.getJSONObject(i).optString("key");
                    JSONObject descuento = new JSONObject();
                    descuento.put("key", SUtil.uuid());
                    descuento.put("monto", descuentosObj.getJSONObject(i).getDouble("monto"));
                    descuento.put("estado", 1);
                    descuento.put("fecha_on", SUtil.now());
                    descuento.put("key_usuario", data.getString("key_usuario"));
                    descuento.put("key_compra_venta", compraVenta.getString("key"));
                    descuento.put("key_descuento", key_descuento);
                    compraVentaDescuentos.put(descuento);
                }
            }

            compraVenta.put("descuentos", descuentosObj);
            conectInstance.insertArray("compra_venta_descuento", compraVentaDescuentos);

            String obs = data.optString("observacion", null);
            if (obs == null) {
                obs = (tipo == "compra" ? "Compra" : "Venta");
                // obs = (tipo.equals("compra") ? "Compra" : "Venta");
            }
            data.put("observacion", obs);

            double total_compra_venta = 0;
            JSONArray comisiones = new JSONArray();
            JSONArray tblCostos = new JSONArray();

            for (int i = 0; i < detalle.length(); i++) {
                JSONObject item = detalle.getJSONObject(i);
                if (!item.has("key_modelo") || item.isNull("key_modelo")) {
                    throw new Exception("El campo key_modelo es requerido en el detalle");
                }
                if (!item.has("cantidad") || item.isNull("cantidad")) {
                    throw new Exception("El campo cantidad es requerido en el detalle");
                }
                if (!item.has("precio_unitario") || item.isNull("precio_unitario")) {
                    throw new Exception("El campo precio_unitario es requerido en el detalle");
                }

                total_compra_venta += item.getDouble("cantidad") * item.getDouble("precio_unitario_base")
                        - item.optDouble("descuento", 0);

                item.put("key", SUtil.uuid());
                item.put("estado", 1);
                item.put("fecha_on", SUtil.now());
                item.put("key_compra_venta", compraVenta.getString("key"));

                if (item.has("key_modelo_cliente") && !item.isNull("key_modelo_cliente")) {

                    JSONObject modeloCliente = InventarioHook.getModeloCliente(item.getString("key_modelo_cliente"));

                    if (modeloCliente == null) {
                        throw new Exception(
                                "El modelo cliente con key " + item.getString("key_modelo_cliente") + " no existe");
                    }

                    JSONObject comision = new JSONObject();
                    comision.put("key", SUtil.uuid());
                    comision.put("estado", 1);
                    comision.put("fecha_on", SUtil.now());
                    comision.put("key_usuario", data.getString("key_usuario"));
                    comision.put("key_compra_venta_detalle", item.getString("key"));
                    comision.put("key_modelo_cliente", item.getString("key_modelo_cliente"));
                    comision.put("descripcion", "Comisión por venta");
                    comision.put("monto", modeloCliente.optDouble("comision", 0) * item.getDouble("cantidad"));
                    comision.put("key_cuenta_contable", modeloCliente.optString("key_cuenta_contable"));
                    comisiones.put(comision);
                }

                // Costos

                JSONArray costos = item.optJSONArray("costos");
                if (costos != null) {
                    for (int j = 0; j < costos.length(); j++) {
                        JSONObject costo = costos.getJSONObject(j);
                        JSONObject objCosto = new JSONObject();
                        objCosto.put("key", SUtil.uuid());
                        objCosto.put("estado", 1);
                        objCosto.put("fecha_on", SUtil.now());
                        objCosto.put("key_usuario", data.getString("key_usuario"));
                        objCosto.put("key_compra_venta_detalle", item.getString("key"));
                        objCosto.put("key_costo", costo.optString("key_modelo_cliente"));
                        objCosto.put("monto", costo.optDouble("monto"));
                        objCosto.put("descripcion", costo.optString("descripcion"));
                        tblCostos.put(objCosto);
                    }
                }

            }

            total_compra_venta = Math.round(total_compra_venta * 100.0) / 100.0; // Redondear a dos decimales
            double descuento = total_compra_venta * (totalDescuento);
            descuento = Math.round(descuento * 100.0) / 100.0; // Redondear a dos decimales
            compraVenta.put("descuento", descuento);
            conectInstance.editObject("compra_venta", compraVenta);

            total_compra_venta -= descuento;

            total_compra_venta = Math.round(total_compra_venta * 100.0) / 100.0;

            JSONObject tiposPago = data.getJSONObject("tipos_pago");
            double montoBase = 0.0;

            JSONArray cuotas = new JSONArray();

            for (int i = 0; i < JSONObject.getNames(tiposPago).length; i++) {
                JSONObject tipoPago = tiposPago.getJSONObject(JSONObject.getNames(tiposPago)[i]);

                JSONObject cuota = new JSONObject();
                cuota.put("key", SUtil.uuid());
                cuota.put("estado", 1);
                cuota.put("fecha_on", SUtil.now());
                cuota.put("fecha", SUtil.now().substring(0, 10));
                cuota.put("key_usuario", data.getString("key_usuario"));
                cuota.put("key_compra_venta", compraVenta.getString("key"));
                cuota.put("key_moneda", tipoPago.getJSONObject("empresa_tipo_pago").getString("key_moneda"));
                cuota.put("codigo", cuotas.length() + "");
                cuota.put("monto_base", tipoPago.getDouble("monto_nacional"));
                montoBase += tipoPago.getDouble("monto_nacional");
                cuota.put("monto", tipoPago.getDouble("monto_extranjera"));
                cuota.put("capital", 0);
                cuota.put("interes", 0);
                cuota.put("estado", 1);
                cuota.put("key_empresa_tipo_pago", tipoPago.getJSONObject("empresa_tipo_pago").optString("key"));
                cuota.put("key_cuenta_contable",
                        tipoPago.getJSONObject("empresa_tipo_pago").optString("key_cuenta_contable"));

                if (tipoPago.getJSONObject("empresa_tipo_pago").getString("key_tipo_pago").equals("credito")) {

                    // Plan de pagos del carrito: [ { fecha, monto } ] en moneda base, tiene que sumar lo del crédito.
                    // Sin plan, una cuota que vence a los dias_credito del tipo de pago (0 o vacío = hoy).
                    JSONArray plan = tipoPago.optJSONArray("plan");
                    JSONObject etpCredito = tipoPago.getJSONObject("empresa_tipo_pago");
                    if (plan == null || plan.length() == 0) {
                        int dias = etpCredito.optInt("dias_credito", 0);
                        String vence = SUtil.now().substring(0, 10);
                        if (dias > 0) vence = java.time.LocalDate.parse(vence).plusDays(dias).toString();
                        plan = new JSONArray().put(new JSONObject().put("fecha", vence).put("monto", tipoPago.getDouble("monto_nacional")));
                    }
                    if (plan.length() > 360) throw new Exception("Máximo 360 cuotas.");
                    double totalCredito = tipoPago.getDouble("monto_nacional");
                    double factor = totalCredito != 0 ? tipoPago.getDouble("monto_extranjera") / totalCredito : 1;
                    double suma = 0;
                    for (int c = 0; c < plan.length(); c++) suma += plan.getJSONObject(c).optDouble("monto", 0);
                    if (Math.abs(suma - totalCredito) > 0.01) {
                        throw new Exception("El plan de pagos suma " + Math.round(suma * 100.0) / 100.0 + " y el crédito es " + totalCredito + ".");
                    }
                    for (int c = 0; c < plan.length(); c++) {
                        JSONObject p = plan.getJSONObject(c);
                        String fecha = p.optString("fecha", "");
                        if (!fecha.matches("\\d{4}-\\d{2}-\\d{2}.*")) throw new Exception("Plan de pagos: la cuota " + (c + 1) + " no tiene una fecha válida.");
                        double montoCuota = Math.round(p.optDouble("monto", 0) * 100.0) / 100.0;
                        if (montoCuota <= 0) throw new Exception("Plan de pagos: la cuota " + (c + 1) + " tiene que ser mayor a 0.");
                        JSONObject cuotaPlan = new JSONObject(cuota.toString());
                        if (c > 0) cuotaPlan.put("key", SUtil.uuid()).put("codigo", (Integer.parseInt(cuota.getString("codigo")) + c) + "");
                        cuotaPlan.put("fecha", fecha.substring(0, 10));
                        cuotaPlan.put("monto_base", montoCuota);
                        cuotaPlan.put("monto", Math.round(montoCuota * factor * 100.0) / 100.0);
                        cuotaPlan.put("descripcion", plan.length() == 1 ? "Cuota Credito" : "Cuota " + (c + 1) + "/" + plan.length());
                        conectInstance.insertObject("cuota", cuotaPlan);
                        if (c > 0) cuotas.put(cuotaPlan);
                    }

                } else {
                    cuota.put("descripcion", "Cuota Contado");
                    conectInstance.insertObject("cuota", cuota);

                    JSONObject cuotaAmortizacion = new JSONObject();
                    cuotaAmortizacion.put("key", SUtil.uuid());
                    cuotaAmortizacion.put("key_cuota", cuota.getString("key"));
                    cuotaAmortizacion.put("estado", 1);
                    cuotaAmortizacion.put("fecha_on", SUtil.now());
                    cuotaAmortizacion.put("fecha", SUtil.now());
                    cuotaAmortizacion.put("key_usuario", data.getString("key_usuario"));
                    cuotaAmortizacion.put("key_compra_venta", compraVenta.getString("key"));
                    cuotaAmortizacion.put("key_caja_detalle", tipoPago.optString("key_caja_detalle", null));
                    cuotaAmortizacion.put("descripcion", "Cuota Amortizacion");
                    cuotaAmortizacion.put("key_moneda",
                            tipoPago.getJSONObject("empresa_tipo_pago").getString("key_moneda"));
                    cuotaAmortizacion.put("key_empresa_tipo_pago",
                            tipoPago.getJSONObject("empresa_tipo_pago").optString("key"));
                    cuotaAmortizacion.put("monto", tipoPago.getDouble("monto_extranjera"));
                    cuotaAmortizacion.put("monto_base", tipoPago.getDouble("monto_nacional"));
                    cuotaAmortizacion.put("capital", 0);
                    cuotaAmortizacion.put("interes", 0);
                    conectInstance.insertObject("cuota_amortizacion", cuotaAmortizacion);

                }
                cuotas.put(cuota);
            }
            montoBase = Math.round(montoBase * 100.0) / 100.0;
            // Compra sin factura con retención (impuestos fase 3b): al retener se le paga al proveedor el total menos la
            // retención; contabilidad calcula cuánto (impuesto/calcular) y lo asienta.
            JSONObject retencion = data.optJSONObject("retencion");
            if (tipo.equals("compra") && retencion != null && !retencion.optString("grupo", "").isEmpty()) {
                if (data.optBoolean("facturar", false))
                    throw new Exception("La retencion es solo para compras sin factura.");
                JSONArray lineas = new JSONArray();
                JSONArray det = data.getJSONArray("detalle");
                for (int i = 0; i < det.length(); i++) {
                    JSONObject d = det.getJSONObject(i);
                    double t = d.getDouble("cantidad") * d.getDouble("precio_unitario_base") - d.optDouble("descuento", 0);
                    lineas.put(new JSONObject().put("key", String.valueOf(i)).put("total", Math.round(t * 100.0) / 100.0));
                }
                JSONObject resp = SocketCliente.sendSinc("contabilidad", new JSONObject()
                        .put("component", "impuesto").put("type", "calcular").put("key_empresa", compraVenta.getString("key_empresa"))
                        .put("data", new JSONObject().put("aplica", "compra").put("facturar", false).put("descuento", descuento)
                                .put("detalle", lineas).put("retencion", retencion)));
                if (resp == null || !"exito".equals(resp.optString("estado")))
                    throw new Exception(resp == null ? "Contabilidad no respondio al calcular la retencion."
                            : resp.optString("error", "Error al calcular la retencion."));
                JSONObject ret = resp.getJSONObject("data").optJSONObject("retencion");
                if (ret == null)
                    throw new Exception("La empresa no tiene configurada la retencion " + retencion.optString("grupo") + ".");
                total_compra_venta = Math.round(ret.getDouble("pago_proveedor") * 100.0) / 100.0;
            }
            if (total_compra_venta != montoBase) {
                throw new Exception("El total de la " + tipo + " no coincide con el total pagado, " + total_compra_venta
                        + " != " + montoBase);
            }

            data.put("cuotas", cuotas);

            JSONObject send = new JSONObject();
            send.put("component", "modelo");
            if (tipo.equals("compra")) {
                send.put("type", "compraCaja");
            } else if (tipo.equals("venta")) {
                send.put("type", "ventaCaja");
            }
            send.put("data", data);
            JSONObject response = SocketCliente.sendSinc("inventario", send);
            if (!response.getString("estado").equals("exito")) {
                throw new Exception(response.optString("error", "Error al registrar la compra"));
            }

            data = response.getJSONObject("data");

            conectInstance.insertArray("compra_venta_detalle", detalle);

            conectInstance.insertArray("comision", comisiones);
            if (tblCostos.length() > 0) {
                conectInstance.insertArray("compra_venta_detalle_costo", tblCostos);
            }
            conectInstance.commit();
            obj.put("data", data);
            obj.put("estado", "exito");
        } catch (Exception e) {
            e.printStackTrace();
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            if (conectInstance != null) {
                conectInstance.rollback();
            }
        } finally {
            if (conectInstance != null) {
                conectInstance.close();
            }
        }
    }

}
