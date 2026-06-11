import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import type { EstadoActuadorSimulacion, SimulationRealtimeDTO } from "../model/simulation.types";
import { clearSimulationSession, getSimulationSession } from "../model/simulationSession.store";
import { listSimulationActuators, toggleSimulationActuator, getRealtimeSimulation } from "../services/simulationApi";
import { connectWebSocket } from "../services/websocket";
import "../styles/simulation.css";

const LOCAL_ACTUADORES: EstadoActuadorSimulacion[] = [
  { IdActuador: 1, label: "VENTILADOR", activo: false, actualizadoEn: "" },
  { IdActuador: 2, label: "RIEGO", activo: false, actualizadoEn: "" },
  { IdActuador: 3, label: "LUZ", activo: false, actualizadoEn: "" },
  { IdActuador: 4, label: "EXTRACTORES DE AIRE", activo: false, actualizadoEn: "" },
  { IdActuador: 5, label: "MALLA", activo: false, actualizadoEn: "" },
];

type ActuatorRealtimeState = Partial<{
  ventilador: boolean;
  bomba: boolean;
  luz: boolean;
  extractor: boolean;
  malla: boolean;
}>;

function normalizeActuatorLabel(value: string): string {
  return value.trim().toLowerCase();
}

function filterAssignedActuators(
  items: EstadoActuadorSimulacion[],
  assignedNames?: string[]
): EstadoActuadorSimulacion[] {
  if (!assignedNames || assignedNames.length === 0) {
    return items;
  }

  const assigned = new Set(assignedNames.map(normalizeActuatorLabel));
  return items.filter((item) => assigned.has(normalizeActuatorLabel(item.label)));
}

function getActuatorKey(label: string): keyof ActuatorRealtimeState | null {
  const value = label.toLowerCase();

  if (value.includes("ventilador")) return "ventilador";
  if (value.includes("riego") || value.includes("bomba")) return "bomba";
  if (value.includes("luz")) return "luz";
  if (value.includes("extractor") || value.includes("extractores")) return "extractor";
  if (value.includes("malla")) return "malla";

  return null;
}

function applyRealtimeActuatorState(
  items: EstadoActuadorSimulacion[],
  realtime: ActuatorRealtimeState
): EstadoActuadorSimulacion[] {
  const actualizadoEn = new Date().toISOString();

  return items.map((item) => {
    const actuatorKey = getActuatorKey(item.label);

    if (!actuatorKey || !(actuatorKey in realtime)) {
      return item;
    }

    return {
      ...item,
      activo: Boolean(realtime[actuatorKey]),
      actualizadoEn,
    };
  });
}

function normalizeRealtimePayload(payload: Partial<SimulationRealtimeDTO>): ActuatorRealtimeState {
  const state: ActuatorRealtimeState = {};

  if ("ventilador" in payload) state.ventilador = Boolean(payload.ventilador);
  if ("bomba" in payload) state.bomba = Boolean(payload.bomba);
  if ("luz" in payload) state.luz = Boolean(payload.luz);
  if ("extractor" in payload) state.extractor = Boolean(payload.extractor);
  if ("malla" in payload) state.malla = Boolean(payload.malla);

  return state;
}

export function SimulationActuatorsPage() {
  const navigate = useNavigate();
  const [items, setItems] = useState<EstadoActuadorSimulacion[]>([]);
  const [realtimeState, setRealtimeState] = useState<ActuatorRealtimeState>({});
  const [error, setError] = useState("");

  useEffect(() => {
    async function load() {
      const session = getSimulationSession();

      console.log("SESSION ACTUADORES:", session);

      if (!session) {
        navigate("/simulacion/inicio", { replace: true });
        return;
      }

      try {
        setError("");

        const assignedActuadores = session.nombresActuador;

        if (session.idSesion.startsWith("local-")) {
          const localItems = filterAssignedActuators(LOCAL_ACTUADORES, assignedActuadores);
          setItems((current) => applyRealtimeActuatorState(localItems, realtimeState));
          return;
        }

        const data = await listSimulationActuators(session.idSesion);
        const filtered = filterAssignedActuators(data, assignedActuadores);

        console.log("ACTUADORES CARGADOS:", filtered);

        setItems(applyRealtimeActuatorState(filtered, realtimeState));
      } catch (loadError) {
        const session = getSimulationSession();
        const fallback = filterAssignedActuators(LOCAL_ACTUADORES, session?.nombresActuador);

        setItems(applyRealtimeActuatorState(fallback, realtimeState));
        setError(loadError instanceof Error ? loadError.message : "No se pudo cargar actuadores");
      }
    }

    void load();
  }, [navigate]);

  useEffect(() => {
    setItems((current) => applyRealtimeActuatorState(current, realtimeState));
  }, [realtimeState]);

  useEffect(() => {
    const session = getSimulationSession();

    if (!session || session.idSesion.startsWith("local-")) {
      return undefined;
    }

    const greenhouseId = session.idInvernadero;

    console.log("SUSCRIBIENDO ACTUADORES A INVERNADERO:", greenhouseId);

    const disconnect = connectWebSocket(greenhouseId, (payload) => {
      const normalized = normalizeRealtimePayload(payload);

      console.log("PAYLOAD WS NORMALIZADO:", normalized);

      if (Object.keys(normalized).length === 0) {
        return;
      }

      setRealtimeState((current) => ({
        ...current,
        ...normalized,
      }));
    });

    async function cargarEstadoInicial() {
      try {
        const realtime = await getRealtimeSimulation(greenhouseId);
        const normalized = normalizeRealtimePayload(realtime);

        console.log("REALTIME INICIAL NORMALIZADO:", normalized);

        setRealtimeState((current) => ({
          ...current,
          ...normalized,
        }));
      } catch (realtimeError) {
        console.error("Error cargando estado inicial de actuadores", realtimeError);
      }
    }

    void cargarEstadoInicial();

    return () => {
      disconnect();
    };
  }, []);

  async function handleToggle(item: EstadoActuadorSimulacion) {
    const session = getSimulationSession();

    if (!session) {
      clearSimulationSession();
      navigate("/simulacion/inicio", { replace: true });
      return;
    }

    if (session.idSesion.startsWith("local-")) {
      setItems((current) =>
        current.map((state) =>
          state.IdActuador === item.IdActuador
            ? { ...state, activo: !state.activo, actualizadoEn: new Date().toISOString() }
            : state
        )
      );

      setError("");
      return;
    }

    const previous = [...items];

    setItems((current) =>
      current.map((state) =>
        state.IdActuador === item.IdActuador
          ? { ...state, activo: !state.activo, actualizadoEn: new Date().toISOString() }
          : state
      )
    );

    try {
      const updated = await toggleSimulationActuator(session.idSesion, item.IdActuador, !item.activo);

      setItems((current) =>
        current.map((state) => (state.IdActuador === updated.IdActuador ? updated : state))
      );

      setError("");
    } catch (toggleError) {
      setItems(previous);
      setError(toggleError instanceof Error ? toggleError.message : "No se pudo actualizar el actuador");
    }
  }

  return (
    <section className="management-page simulation-actuators-page" aria-label="Simulacion - Actuadores">
      <div className="management-card simulation-card actuators-card">
        <h1>Sistema Modular</h1>

        <div className="actuator-grid">
          {items.map((item) => (
            <div key={item.IdActuador} className="actuator-item">
              <button
                type="button"
                className={item.activo ? "actuator-circle active" : "actuator-circle inactive"}
                onClick={() => void handleToggle(item)}
                aria-label={item.label}
              >
                <span className="actuator-inner-icon" aria-hidden="true" />
              </button>

              <p className="actuator-label">{item.label}</p>
            </div>
          ))}
        </div>

        {error ? <p className="field-error">{error}</p> : null}
      </div>
    </section>
  );
}