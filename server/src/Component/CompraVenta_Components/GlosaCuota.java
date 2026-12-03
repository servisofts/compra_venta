package Component.CompraVenta_Components;

import org.json.JSONObject;

import Servisofts.SocketCliente.SocketCliente;

/**
 * Nombre del cliente o proveedor para las glosas de cuotas (2026-12-03): el de compra_venta.cliente y, si no viene
 * (muchas compras no lo traen), CRM cliente getByKey. "" si no hay.
 */
public class GlosaCuota {
    public static String nombre(String razonSocial, String keyCliente) {
        String rs = razonSocial == null ? "" : razonSocial.trim();
        if (!rs.isEmpty() && !rs.equalsIgnoreCase("null") && !rs.equalsIgnoreCase("S/N")) return rs;
        if (keyCliente == null || keyCliente.isEmpty() || keyCliente.equals("null")) return "";
        try {
            JSONObject resp = SocketCliente.sendSinc("crm", new JSONObject()
                    .put("component", "cliente").put("type", "getByKey").put("key", keyCliente), 5000);
            if (resp == null || !"exito".equals(resp.optString("estado"))) return "";
            JSONObject data = resp.optJSONObject("data");
            JSONObject c = data == null ? null : data.has("key") ? data : data.optJSONObject(keyCliente);
            if (c == null) return "";
            String r = c.optString("razon_social", "").trim();
            if (!r.isEmpty() && !r.equalsIgnoreCase("null")) return r;
            return (c.optString("nombres", "") + " " + c.optString("apellidos", "")).replace("null", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** "1/3" si se sabe el total; si no, el código. */
    public static String numero(String codigo, int total) {
        String c = codigo == null || codigo.equals("null") ? "" : codigo.trim();
        return total > 0 && !c.isEmpty() ? c + "/" + total : c;
    }

    public static String monto(double v) {
        java.text.DecimalFormatSymbols s = new java.text.DecimalFormatSymbols(new java.util.Locale("es", "BO"));
        s.setDecimalSeparator(','); s.setGroupingSeparator('.');
        return new java.text.DecimalFormat(v == Math.rint(v) ? "#,##0" : "#,##0.00", s).format(v);
    }

    public static String corto(String s) {
        s = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return s.length() <= 150 ? s : s.substring(0, 149) + "…";
    }
}
