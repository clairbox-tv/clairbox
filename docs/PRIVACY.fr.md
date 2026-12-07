# Clairbox pour Android : politique de confidentialité

*Dernière mise à jour : 7 décembre 2026.* [English version](PRIVACY.md)

Clairbox est une application libre et gratuite (licence MIT) qui configure une box Android TV, Google TV ou Fire TV
depuis votre téléphone, sur votre réseau domestique. Cette politique couvre l’application Android Clairbox, dans son
édition Google Play et son édition complète. Elle est publiée par le projet Clairbox, dont le code source est sur
<https://github.com/clairbox-tv/clairbox> : tout ce qui est décrit ici peut être vérifié dans ce code.

## En bref

- **Aucune donnée n’est collectée et aucune donnée n’est partagée.** Rien n’est envoyé au projet Clairbox ni à
  personne d’autre.
- Pas de compte, pas de connexion.
- Pas de statistiques d’usage, pas de service de rapports de plantage, pas de publicité, pas de SDK publicitaire,
  pas de pistage.
- L’application ne communique qu’avec la box TV que vous choisissez, sur votre réseau local.

## Ce qui reste sur votre téléphone

Clairbox conserve les éléments suivants dans son stockage privé sur votre téléphone. Les autres applications ne
peuvent pas les lire, et ils sont exclus des sauvegardes Android et des transferts d’un appareil à l’autre.

- **La clé ADB du téléphone** : une paire de clés que l’application crée la première fois, pour que votre box
  reconnaisse ce téléphone (comme un ordinateur qui utilise `adb`). La clé privée est chiffrée en AES-256-GCM avec une
  clé détenue par le Keystore Android de votre téléphone, et ne quitte jamais le téléphone.
- **Le journal des modifications** : pour chaque box configurée, ce que Clairbox a changé (applications désactivées,
  réglages modifiés) et la valeur précédente de chaque réglage, pour que vous puissiez tout annuler plus tard depuis
  l’Historique.
- **La liste de vos box** : le nom que la box se donne, son adresse et son port sur votre réseau, et un identifiant lu
  sur la box (son Android ID, ou une valeur dérivée de son numéro de série) qui sert uniquement à associer une box à
  son journal.
- **Quelques réglages** : si vous avez accepté l’avertissement d’accueil, la version du catalogue signé utilisée, et
  les adresses des box dont l’accès réseau reste à fermer.

Le code d’association à 6 chiffres que vous tapez pour le débogage sans fil est utilisé une fois, sur le téléphone,
et n’est pas conservé.

Vous pouvez tout effacer à tout moment en désinstallant Clairbox, ou avec **Paramètres > Applications > Clairbox >
Stockage > Effacer le stockage** sur votre téléphone. Pour retirer aussi le téléphone de votre box, révoquez son
autorisation dans les options pour les développeurs de la box (**Révoquer les autorisations de débogage USB**). Les
modifications faites sur la box peuvent être annulées depuis l’Historique avant cela.

## Ce qui est envoyé, et où

- **Depuis le téléphone, uniquement vers votre box, sur votre réseau local.** Clairbox cherche les box sur votre Wi-Fi
  en essayant de se connecter aux ports de débogage des adresses de votre réseau local. Il se connecte ensuite à la
  box que vous choisissez avec le protocole de débogage d’Android (ADB), avec votre autorisation sur la TV. Il envoie
  la clé ADB publique du téléphone et des commandes d’une liste fermée (lire le modèle, la version d’Android, l’espace
  libre et la liste des applications installées, désactiver puis réactiver des applications préinstallées, modifier
  et rétablir quelques réglages, ouvrir une application ou une page du store, fermer l’accès réseau). Ce qui est lu
  sur la box sert, sur le téléphone, à vous montrer les modifications possibles ; seul ce qui est nécessaire pour les
  annuler est conservé, dans le journal.
- **Rien ne passe par Internet depuis le téléphone.** L’application n’a pas de serveur. Le catalogue des
  modifications possibles fait partie de l’application et sa signature est vérifiée sur le téléphone. Les liens de
  l’écran À propos (code source, licences, cette politique) s’ouvrent dans votre navigateur seulement quand vous les
  touchez.
- **Ce que la box fait elle-même à votre demande.** Quand vous choisissez une application, Clairbox ouvre sa page dans
  le store de la box (Google Play Store, ou Amazon Appstore sur Fire TV) ; vous l’installez avec la télécommande, avec
  le compte déjà utilisé sur la box. Si vous choisissez un DNS privé, la box envoie ses requêtes DNS au fournisseur
  choisi, et Clairbox fait vérifier à la box qu’elle accède toujours à Internet (elle résout et « pingue »
  `connectivitycheck.gstatic.com`). Ce trafic est celui de la box, soumis aux politiques de ces services ; Clairbox
  n’en reçoit rien.

## Autorisations

| Autorisation | Pourquoi |
|---|---|
| `INTERNET` | Android l’exige pour toute connexion réseau, y compris la connexion ADB à votre box sur votre réseau local. Clairbox ne se connecte à aucun serveur sur Internet. |
| `ACCESS_NETWORK_STATE` | Savoir si le téléphone est en Wi-Fi (ou Ethernet) et lire sa propre adresse locale, pour ne chercher que sur votre réseau local. |
| `ACCESS_WIFI_STATE` | État du Wi-Fi du téléphone, pour la même raison. Clairbox ne lit ni le nom de votre Wi-Fi ni les réseaux voisins, et ne demande pas votre position. |

## Enfants

Clairbox est un outil destiné aux adultes qui configurent leur propre box TV. Il ne s’adresse pas aux enfants et ne
collecte de données sur personne, enfants compris.

## Sécurité

La clé ADB est chiffrée sur le téléphone (voir plus haut). L’association et les connexions aux box en débogage sans
fil utilisent TLS. À la fin de chaque session, Clairbox ferme l’accès réseau à la box et propose de désactiver le
débogage sur la TV. Pour signaler un problème de sécurité, utilisez le signalement privé de GitHub : **Security >
Report a vulnerability** sur <https://github.com/clairbox-tv/clairbox> (voir [SECURITY.md](../SECURITY.md)).

## Modifications de cette politique

Les modifications sont publiées dans ce fichier, avec une nouvelle date en haut ; son historique est public dans le
dépôt. Une modification qui collecterait ou partagerait des données exigerait d’abord une nouvelle version de
l’application et une mise à jour de la section « Sécurité des données » de Google Play.

## Contact

Questions sur cette politique : ouvrez une issue sur <https://github.com/clairbox-tv/clairbox/issues>, ou utilisez
l’adresse e-mail de contact indiquée sur la page Google Play de l’application.
