package pe.radio.orbita360;

/** Las vistas de la cámara 360 y qué botón muestra cada una. Mismos números y mismo orden que la app original. */
final class Vistas {
    static final int RONDA_ADELANTE = 0, RONDA_ATRAS = 1, SIN_CURVA_DEL = 13, SIN_CURVA_TRA = 14, CAM_DEL = 28, CAM_TRA = 29, CAM_IZQ = 30, CAM_DER = 31,
            TRES_PLANOS_DEL = 35, TRES_PLANOS_TRA = 36, GIRO_IZQ_DEL = 37, GIRO_DER_DEL = 38, GIRO_IZQ_TRA = 39, GIRO_DER_TRA = 40,
            LLANTAS_DEL = 41, LLANTA_IZQ = 43, LLANTA_DER = 44, ANCHO = 47, ARRIBA_GIRADA = 49, CERCA_DEL = 51, CERCA_TRA = 54, VUELTA = 58, CUATRO = 90;   // CUATRO: las cuatro cámaras a la vez, solo para ver videos

    static final int ADELANTE = 0, ATRAS = 1, IZQUIERDA = 2, DERECHA = 3, ANCHO_B = 4, RADAR = 5, PLANOS = 6, ROTAR = 7;

    /** Por modo (0 = 2D, 1 = 3D) y botón: vistas por las que pasa al volver a tocarlo. */
    static final int[][][] DE = {
            {{CAM_DEL, SIN_CURVA_DEL}, {CAM_TRA, SIN_CURVA_TRA}, {CAM_IZQ, LLANTA_IZQ, GIRO_IZQ_DEL, GIRO_IZQ_TRA}, {CAM_DER, LLANTA_DER, GIRO_DER_DEL, GIRO_DER_TRA},
                    {ANCHO, LLANTAS_DEL}, {CERCA_DEL, CERCA_TRA, ARRIBA_GIRADA}, {TRES_PLANOS_DEL, TRES_PLANOS_TRA}},
            {{CAM_DEL, RONDA_ADELANTE}, {CAM_TRA, RONDA_ATRAS}, {GIRO_IZQ_DEL, GIRO_IZQ_TRA}, {GIRO_DER_DEL, GIRO_DER_TRA},
                    {ANCHO, LLANTAS_DEL}, {CERCA_DEL, CERCA_TRA, ARRIBA_GIRADA}, {TRES_PLANOS_DEL, TRES_PLANOS_TRA}, {VUELTA}}};

    static final String[][][] ICONO = {
            {{"qianshiyuantu", "qianshiquji"}, {"houshiyuantu", "houshiquji"}, {"zuoshiyuantu", "zuoshiquji", "3dhoushizuo", "3dqianshiyou"}, {"youshiyuantu", "youshiquji", "3dhoushiyou", "3dqianshizuo"},
                    {"xiankuanzhong", "xiankuanzuo"}, {"leidaqian", "leidahou", "leidaquan"}, {"liumeitiqian", "liumeitihou"}},
            {{"qianshiyuantu", "3dqianshi"}, {"houshiyuantu", "3dhoushi"}, {"3dhoushizuo", "3dqianshiyou"}, {"3dhoushiyou", "3dqianshizuo"},
                    {"xiankuanzhong", "xiankuanzuo"}, {"leidaqian", "leidahou", "leidaquan"}, {"liumeitiqian", "liumeitihou"}, {"huanshi"}}};

    /** Solo se ven a pantalla completa. */
    static boolean completa(int v) { return v == TRES_PLANOS_DEL || v == TRES_PLANOS_TRA || v == ARRIBA_GIRADA || v == VUELTA; }
    static boolean tresD(int v) { return v == RONDA_ADELANTE || v == RONDA_ATRAS || v >= GIRO_IZQ_DEL && v <= GIRO_DER_TRA || v == CERCA_DEL || v == CERCA_TRA || v == VUELTA; }
    static boolean haciaAtras(int v) { return v == CAM_TRA || v == SIN_CURVA_TRA || v == RONDA_ATRAS || v == CERCA_TRA || v == TRES_PLANOS_TRA; }

    static String nombre(int v) {
        switch (v) {
            case RONDA_ADELANTE: return "3D hacia adelante";
            case RONDA_ATRAS: return "3D hacia atrás";
            case SIN_CURVA_DEL: return "Adelante sin curva";
            case SIN_CURVA_TRA: return "Atrás sin curva";
            case CAM_DEL: return "Cámara de adelante";
            case CAM_TRA: return "Cámara de atrás";
            case CAM_IZQ: return "Cámara izquierda";
            case CAM_DER: return "Cámara derecha";
            case TRES_PLANOS_DEL: return "Panorámica adelante";
            case TRES_PLANOS_TRA: return "Panorámica atrás";
            case GIRO_IZQ_DEL: return "3D costado izquierdo";
            case GIRO_DER_DEL: return "3D costado derecho";
            case GIRO_IZQ_TRA: return "3D izquierda hacia atrás";
            case GIRO_DER_TRA: return "3D derecha hacia atrás";
            case LLANTAS_DEL: return "Llantas de adelante";
            case LLANTA_IZQ: return "Llanta izquierda";
            case LLANTA_DER: return "Llanta derecha";
            case ANCHO: return "Ancho del carro";
            case ARRIBA_GIRADA: return "Desde arriba";
            case CERCA_DEL: return "Cerca adelante";
            case CERCA_TRA: return "Cerca atrás";
            case VUELTA: return "Vuelta al carro";
            default: return "";
        }
    }
}
