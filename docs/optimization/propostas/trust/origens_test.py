"""Modelo de decisão da proposta A08, sem integração ao transporte do app."""
import unittest
from urllib.parse import urlsplit


def origem(url):
    parts = urlsplit(url)
    default = {"https": 443, "http": 80}[parts.scheme]
    return (parts.scheme, parts.hostname, parts.port if parts.port is not None else default)


def decisao(inicial, destino, cadeia_valida, fingerprint, excecoes, delegacoes):
    anterior, atual = origem(inicial), origem(destino)
    if anterior[0] == "https" and atual[0] != "https":
        return False, set()
    if not cadeia_valida and fingerprint not in excecoes.get(atual, set()):
        return False, set()
    headers = {"range"}
    if anterior == atual:
        headers.update({"authorization", "cookie", "x-private"})
    else:
        headers.update(delegacoes.get(atual, set()))
    return True, headers


class Origens(unittest.TestCase):
    def test_matriz(self):
        inicial = "https://media.example.test/item"
        cdn = "https://cdn.example.test/segment"
        particular = "https://192.0.2.8:8443/"
        delegacoes = {origem(cdn): {"authorization"}}
        excecoes = {origem(particular): {"fixture-cert-A"}}
        for destino, valido, cert, esperado in [
            ("https://MEDIA.example.test:443/playlist", True, "", (True, {"range", "authorization", "cookie", "x-private"})),
            ("https://media.example.test:8443/", True, "", (True, {"range"})),
            (cdn, True, "", (True, {"range", "authorization"})),
            ("https://elsewhere.example.test/", True, "", (True, {"range"})),
            ("http://media.example.test/", True, "", (False, set())),
            (particular, False, "fixture-cert-B", (False, set())),
            (particular, False, "fixture-cert-A", (True, {"range"})),
            (cdn, False, "fixture-cert-A", (False, set())),
        ]:
            with self.subTest(destino=destino, certificado=cert):
                self.assertEqual(esperado, decisao(inicial, destino, valido, cert, excecoes, delegacoes))


if __name__ == "__main__":
    unittest.main()
