import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AuthProvider } from './auth/AuthContext';
import { Layout } from './componentes/Layout';
import { Protegida } from './componentes/Protegida';
import { Admin } from './paginas/admin/Admin';
import { Catalogo } from './paginas/Catalogo';
import { Evento } from './paginas/Evento';
import { MeusIngressos } from './paginas/MeusIngressos';
import { MeusPedidos } from './paginas/MeusPedidos';
import { Portaria } from './paginas/operador/Portaria';
import { GerirEvento } from './paginas/organizador/GerirEvento';
import { MeusEventos } from './paginas/organizador/MeusEventos';
import { NovoEvento } from './paginas/organizador/NovoEvento';
import { PainelEvento } from './paginas/organizador/PainelEvento';
import { Pedido } from './paginas/Pedido';
import { SolicitarOrganizador } from './paginas/SolicitarOrganizador';

export function App() {
  return (
    <AuthProvider>
      <BrowserRouter>
        <Routes>
          <Route element={<Layout />}>
            <Route index element={<Catalogo />} />
            <Route path="eventos/:id" element={<Evento />} />
            <Route path="pedidos" element={<Protegida papeis={['CLIENTE']}><MeusPedidos /></Protegida>} />
            <Route path="pedidos/:id" element={<Protegida papeis={['CLIENTE']}><Pedido /></Protegida>} />
            <Route path="ingressos" element={<Protegida papeis={['CLIENTE']}><MeusIngressos /></Protegida>} />
            <Route path="organizador/solicitar" element={<Protegida papeis={['CLIENTE']}><SolicitarOrganizador /></Protegida>} />
            <Route path="organizador" element={<Protegida papeis={['ORGANIZADOR']}><MeusEventos /></Protegida>} />
            <Route path="organizador/eventos/novo" element={<Protegida papeis={['ORGANIZADOR']}><NovoEvento /></Protegida>} />
            <Route path="organizador/eventos/:id" element={<Protegida papeis={['ORGANIZADOR']}><GerirEvento /></Protegida>} />
            <Route path="organizador/eventos/:id/painel" element={<Protegida papeis={['ORGANIZADOR', 'ADMIN']}><PainelEvento /></Protegida>} />
            <Route path="portaria" element={<Protegida papeis={['OPERADOR']}><Portaria /></Protegida>} />
            <Route path="admin/*" element={<Protegida papeis={['ADMIN']}><Admin /></Protegida>} />
            <Route path="*" element={<p>Página não encontrada.</p>} />
          </Route>
        </Routes>
      </BrowserRouter>
    </AuthProvider>
  );
}
