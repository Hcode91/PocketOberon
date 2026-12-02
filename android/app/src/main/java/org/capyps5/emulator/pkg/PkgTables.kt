// SPDX-FileCopyrightText: Copyright 2024 shadPS4 Emulator Project
// SPDX-License-Identifier: GPL-2.0-or-later
// Generated from shadPS4's src/core/file_format/pkg_type.cpp and src/core/crypto/keys.h
// (commit 99332e4e, the last version with PKG extraction).

package org.capyps5.emulator.pkg

internal object PkgTables {
    /** sce_sys file name of each PKG entry type, as shadPS4 extracted them. */
    val entryNames: Map<Int, String> by lazy {
        ENTRY_TABLE.split(';').filter { it.isNotEmpty() }.associate {
            val eq = it.indexOf('=')
            it.substring(0, eq).toInt(16) to it.substring(eq + 1)
        }
    }

    private const val ENTRY_TABLE =
        "1=digests;10=entry_keys;20=image_key;80=general_digests;100=metas;200=entry_names;400=license.dat;401=license.info;" +
        "402=nptitle.dat;403=npbind.dat;404=selfinfo.dat;406=imageinfo.dat;407=target-deltainfo.dat;408=origin-deltainfo.dat;409=psreserved.dat;1000=param.sfo;" +
        "1001=playgo-chunk.dat;1002=playgo-chunk.sha;1003=playgo-manifest.xml;1004=pronunciation.xml;1005=pronunciation.sig;1006=pic1.png;1007=pubtoolinfo.dat;1008=app/playgo-chunk.dat;" +
        "1009=app/playgo-chunk.sha;100a=app/playgo-manifest.xml;100b=shareparam.json;100c=shareoverlayimage.png;100d=save_data.png;100e=shareprivacyguardimage.png;1200=icon0.png;1201=icon0_00.png;" +
        "1202=icon0_01.png;1203=icon0_02.png;1204=icon0_03.png;1205=icon0_04.png;1206=icon0_05.png;1207=icon0_06.png;1208=icon0_07.png;1209=icon0_08.png;" +
        "120a=icon0_09.png;120b=icon0_10.png;120c=icon0_11.png;120d=icon0_12.png;120e=icon0_13.png;120f=icon0_14.png;1210=icon0_15.png;1211=icon0_16.png;" +
        "1212=icon0_17.png;1213=icon0_18.png;1214=icon0_19.png;1215=icon0_20.png;1216=icon0_21.png;1217=icon0_22.png;1218=icon0_23.png;1219=icon0_24.png;" +
        "121a=icon0_25.png;121b=icon0_26.png;121c=icon0_27.png;121d=icon0_28.png;121e=icon0_29.png;121f=icon0_30.png;1220=pic0.png;1240=snd0.at9;" +
        "1241=pic1_00.png;1242=pic1_01.png;1243=pic1_02.png;1244=pic1_03.png;1245=pic1_04.png;1246=pic1_05.png;1247=pic1_06.png;1248=pic1_07.png;" +
        "1249=pic1_08.png;124a=pic1_09.png;124b=pic1_10.png;124c=pic1_11.png;124d=pic1_12.png;124e=pic1_13.png;124f=pic1_14.png;1250=pic1_15.png;" +
        "1251=pic1_16.png;1252=pic1_17.png;1253=pic1_18.png;1254=pic1_19.png;1255=pic1_20.png;1256=pic1_21.png;1257=pic1_22.png;1258=pic1_23.png;" +
        "1259=pic1_24.png;125a=pic1_25.png;125b=pic1_26.png;125c=pic1_27.png;125d=pic1_28.png;125e=pic1_29.png;125f=pic1_30.png;1260=changeinfo/changeinfo.xml;" +
        "1261=changeinfo/changeinfo_00.xml;1262=changeinfo/changeinfo_01.xml;1263=changeinfo/changeinfo_02.xml;1264=changeinfo/changeinfo_03.xml;1265=changeinfo/changeinfo_04.xml;1266=changeinfo/changeinfo_05.xml;1267=changeinfo/changeinfo_06.xml;1268=changeinfo/changeinfo_07.xml;" +
        "1269=changeinfo/changeinfo_08.xml;126a=changeinfo/changeinfo_09.xml;126b=changeinfo/changeinfo_10.xml;126c=changeinfo/changeinfo_11.xml;126d=changeinfo/changeinfo_12.xml;126e=changeinfo/changeinfo_13.xml;126f=changeinfo/changeinfo_14.xml;1270=changeinfo/changeinfo_15.xml;" +
        "1271=changeinfo/changeinfo_16.xml;1272=changeinfo/changeinfo_17.xml;1273=changeinfo/changeinfo_18.xml;1274=changeinfo/changeinfo_19.xml;1275=changeinfo/changeinfo_20.xml;1276=changeinfo/changeinfo_21.xml;1277=changeinfo/changeinfo_22.xml;1278=changeinfo/changeinfo_23.xml;" +
        "1279=changeinfo/changeinfo_24.xml;127a=changeinfo/changeinfo_25.xml;127b=changeinfo/changeinfo_26.xml;127c=changeinfo/changeinfo_27.xml;127d=changeinfo/changeinfo_28.xml;127e=changeinfo/changeinfo_29.xml;127f=changeinfo/changeinfo_30.xml;1280=icon0.dds;" +
        "1281=icon0_00.dds;1282=icon0_01.dds;1283=icon0_02.dds;1284=icon0_03.dds;1285=icon0_04.dds;1286=icon0_05.dds;1287=icon0_06.dds;1288=icon0_07.dds;" +
        "1289=icon0_08.dds;128a=icon0_09.dds;128b=icon0_10.dds;128c=icon0_11.dds;128d=icon0_12.dds;128e=icon0_13.dds;128f=icon0_14.dds;1290=icon0_15.dds;" +
        "1291=icon0_16.dds;1292=icon0_17.dds;1293=icon0_18.dds;1294=icon0_19.dds;1295=icon0_20.dds;1296=icon0_21.dds;1297=icon0_22.dds;1298=icon0_23.dds;" +
        "1299=icon0_24.dds;129a=icon0_25.dds;129b=icon0_26.dds;129c=icon0_27.dds;129d=icon0_28.dds;129e=icon0_29.dds;129f=icon0_30.dds;12a0=pic0.dds;" +
        "12c0=pic1.dds;12c1=pic1_00.dds;12c2=pic1_01.dds;12c3=pic1_02.dds;12c4=pic1_03.dds;12c5=pic1_04.dds;12c6=pic1_05.dds;12c7=pic1_06.dds;" +
        "12c8=pic1_07.dds;12c9=pic1_08.dds;12ca=pic1_09.dds;12cb=pic1_10.dds;12cc=pic1_11.dds;12cd=pic1_12.dds;12ce=pic1_13.dds;12cf=pic1_14.dds;" +
        "12d0=pic1_15.dds;12d1=pic1_16.dds;12d2=pic1_17.dds;12d3=pic1_18.dds;12d4=pic1_19.dds;12d5=pic1_20.dds;12d6=pic1_21.dds;12d7=pic1_22.dds;" +
        "12d8=pic1_23.dds;12d9=pic1_24.dds;12da=pic1_25.dds;12db=pic1_26.dds;12dc=pic1_27.dds;12dd=pic1_28.dds;12de=pic1_29.dds;12df=pic1_30.dds;" +
        "1400=trophy/trophy00.trp;1401=trophy/trophy01.trp;1402=trophy/trophy02.trp;1403=trophy/trophy03.trp;1404=trophy/trophy04.trp;1405=trophy/trophy05.trp;1406=trophy/trophy06.trp;1407=trophy/trophy07.trp;" +
        "1408=trophy/trophy08.trp;1409=trophy/trophy09.trp;140a=trophy/trophy10.trp;140b=trophy/trophy11.trp;140c=trophy/trophy12.trp;140d=trophy/trophy13.trp;140e=trophy/trophy14.trp;140f=trophy/trophy15.trp;" +
        "1410=trophy/trophy16.trp;1411=trophy/trophy17.trp;1412=trophy/trophy18.trp;1413=trophy/trophy19.trp;1414=trophy/trophy20.trp;1415=trophy/trophy21.trp;1416=trophy/trophy22.trp;1417=trophy/trophy23.trp;" +
        "1418=trophy/trophy24.trp;1419=trophy/trophy25.trp;141a=trophy/trophy26.trp;141b=trophy/trophy27.trp;141c=trophy/trophy28.trp;141d=trophy/trophy29.trp;141e=trophy/trophy30.trp;141f=trophy/trophy31.trp;" +
        "1420=trophy/trophy32.trp;1421=trophy/trophy33.trp;1422=trophy/trophy34.trp;1423=trophy/trophy35.trp;1424=trophy/trophy36.trp;1425=trophy/trophy37.trp;1426=trophy/trophy38.trp;1427=trophy/trophy39.trp;" +
        "1428=trophy/trophy40.trp;1429=trophy/trophy41.trp;142a=trophy/trophy42.trp;142b=trophy/trophy43.trp;142c=trophy/trophy44.trp;142d=trophy/trophy45.trp;142e=trophy/trophy46.trp;142f=trophy/trophy47.trp;" +
        "1430=trophy/trophy48.trp;1431=trophy/trophy49.trp;1432=trophy/trophy50.trp;1433=trophy/trophy51.trp;1434=trophy/trophy52.trp;1435=trophy/trophy53.trp;1436=trophy/trophy54.trp;1437=trophy/trophy55.trp;" +
        "1438=trophy/trophy56.trp;1439=trophy/trophy57.trp;143a=trophy/trophy58.trp;143b=trophy/trophy59.trp;143c=trophy/trophy60.trp;143d=trophy/trophy61.trp;143e=trophy/trophy62.trp;143f=trophy/trophy63.trp;" +
        "1440=trophy/trophy64.trp;1441=trophy/trophy65.trp;1442=trophy/trophy66.trp;1443=trophy/trophy67.trp;1444=trophy/trophy68.trp;1445=trophy/trophy69.trp;1446=trophy/trophy70.trp;1447=trophy/trophy71.trp;" +
        "1448=trophy/trophy72.trp;1449=trophy/trophy73.trp;144a=trophy/trophy74.trp;144b=trophy/trophy75.trp;144c=trophy/trophy76.trp;144d=trophy/trophy77.trp;144e=trophy/trophy78.trp;144f=trophy/trophy79.trp;" +
        "1450=trophy/trophy80.trp;1451=trophy/trophy81.trp;1452=trophy/trophy82.trp;1453=trophy/trophy83.trp;1454=trophy/trophy84.trp;1455=trophy/trophy85.trp;1456=trophy/trophy86.trp;1457=trophy/trophy87.trp;" +
        "1458=trophy/trophy88.trp;1459=trophy/trophy89.trp;145a=trophy/trophy90.trp;145b=trophy/trophy91.trp;145c=trophy/trophy92.trp;145d=trophy/trophy93.trp;145e=trophy/trophy94.trp;145f=trophy/trophy95.trp;" +
        "1460=trophy/trophy96.trp;1461=trophy/trophy97.trp;1462=trophy/trophy98.trp;1463=trophy/trophy99.trp;1600=keymap_rp/001.png;1601=keymap_rp/002.png;1602=keymap_rp/003.png;1603=keymap_rp/004.png;" +
        "1604=keymap_rp/005.png;1605=keymap_rp/006.png;1606=keymap_rp/007.png;1607=keymap_rp/008.png;1608=keymap_rp/009.png;1609=keymap_rp/010.png;1610=keymap_rp/00/001.png;1611=keymap_rp/00/002.png;" +
        "1612=keymap_rp/00/003.png;1613=keymap_rp/00/004.png;1614=keymap_rp/00/005.png;1615=keymap_rp/00/006.png;1616=keymap_rp/00/007.png;1617=keymap_rp/00/008.png;1618=keymap_rp/00/009.png;1619=keymap_rp/00/010.png;" +
        "1620=keymap_rp/01/001.png;1621=keymap_rp/01/002.png;1622=keymap_rp/01/003.png;1623=keymap_rp/01/004.png;1624=keymap_rp/01/005.png;1625=keymap_rp/01/006.png;1626=keymap_rp/01/007.png;1627=keymap_rp/01/008.png;" +
        "1628=keymap_rp/01/009.png;1629=keymap_rp/01/010.png;1630=keymap_rp/02/001.png;1631=keymap_rp/02/002.png;1632=keymap_rp/02/003.png;1633=keymap_rp/02/004.png;1634=keymap_rp/02/005.png;1635=keymap_rp/02/006.png;" +
        "1636=keymap_rp/02/007.png;1637=keymap_rp/02/008.png;1638=keymap_rp/02/009.png;1639=keymap_rp/02/010.png;1640=keymap_rp/03/001.png;1641=keymap_rp/03/002.png;1642=keymap_rp/03/003.png;1643=keymap_rp/03/004.png;" +
        "1644=keymap_rp/03/005.png;1645=keymap_rp/03/006.png;1646=keymap_rp/03/007.png;1647=keymap_rp/03/008.png;1648=keymap_rp/03/0010.png;1650=keymap_rp/04/001.png;1651=keymap_rp/04/002.png;1652=keymap_rp/04/003.png;" +
        "1653=keymap_rp/04/004.png;1654=keymap_rp/04/005.png;1655=keymap_rp/04/006.png;1656=keymap_rp/04/007.png;1657=keymap_rp/04/008.png;1658=keymap_rp/04/009.png;1659=keymap_rp/04/010.png;1660=keymap_rp/05/001.png;" +
        "1661=keymap_rp/05/002.png;1662=keymap_rp/05/003.png;1663=keymap_rp/05/004.png;1664=keymap_rp/05/005.png;1665=keymap_rp/05/006.png;1666=keymap_rp/05/007.png;1667=keymap_rp/05/008.png;1668=keymap_rp/05/009.png;" +
        "1669=keymap_rp/05/010.png;1670=keymap_rp/06/001.png;1671=keymap_rp/06/002.png;1672=keymap_rp/06/003.png;1673=keymap_rp/06/004.png;1674=keymap_rp/06/005.png;1675=keymap_rp/06/006.png;1676=keymap_rp/06/007.png;" +
        "1677=keymap_rp/06/008.png;1678=keymap_rp/06/009.png;1679=keymap_rp/06/010.png;1680=keymap_rp/07/001.png;1681=keymap_rp/07/002.png;1682=keymap_rp/07/003.png;1683=keymap_rp/07/004.png;1684=keymap_rp/07/005.png;" +
        "1685=keymap_rp/07/006.png;1686=keymap_rp/07/007.png;1687=keymap_rp/07/008.png;1688=keymap_rp/07/009.png;1689=keymap_rp/07/010.png;1690=keymap_rp/08/001.png;1691=keymap_rp/08/002.png;1692=keymap_rp/08/003.png;" +
        "1693=keymap_rp/08/004.png;1694=keymap_rp/08/005.png;1695=keymap_rp/08/006.png;1696=keymap_rp/08/007.png;1697=keymap_rp/08/008.png;1698=keymap_rp/08/009.png;1699=keymap_rp/08/010.png;16a0=keymap_rp/09/001.png;" +
        "16a1=keymap_rp/09/002.png;16a2=keymap_rp/09/003.png;16a3=keymap_rp/09/004.png;16a4=keymap_rp/09/005.png;16a5=keymap_rp/09/006.png;16a6=keymap_rp/09/007.png;16a7=keymap_rp/09/008.png;16a8=keymap_rp/09/009.png;" +
        "16a9=keymap_rp/09/010.png;16b0=keymap_rp/10/001.png;16b1=keymap_rp/10/002.png;16b2=keymap_rp/10/003.png;16b3=keymap_rp/10/004.png;16b4=keymap_rp/10/005.png;16b5=keymap_rp/10/006.png;16b6=keymap_rp/10/007.png;" +
        "16b7=keymap_rp/10/008.png;16b8=keymap_rp/10/009.png;16b9=keymap_rp/10/010.png;16c0=keymap_rp/11/001.png;16c1=keymap_rp/11/002.png;16c2=keymap_rp/11/003.png;16c3=keymap_rp/11/004.png;16c4=keymap_rp/11/005.png;" +
        "16c5=keymap_rp/11/006.png;16c6=keymap_rp/11/007.png;16c7=keymap_rp/11/008.png;16c8=keymap_rp/11/009.png;16c9=keymap_rp/11/010.png;16d0=keymap_rp/12/001.png;16d1=keymap_rp/12/002.png;16d2=keymap_rp/12/003.png;" +
        "16d3=keymap_rp/12/004.png;16d4=keymap_rp/12/005.png;16d5=keymap_rp/12/006.png;16d6=keymap_rp/12/007.png;16d7=keymap_rp/12/008.png;16d8=keymap_rp/12/009.png;16d9=keymap_rp/12/010.png;16e0=keymap_rp/13/001.png;" +
        "16e1=keymap_rp/13/002.png;16e2=keymap_rp/13/003.png;16e3=keymap_rp/13/004.png;16e4=keymap_rp/13/005.png;16e5=keymap_rp/13/006.png;16e6=keymap_rp/13/007.png;16e7=keymap_rp/13/008.png;16e8=keymap_rp/13/009.png;" +
        "16e9=keymap_rp/13/010.png;16f0=keymap_rp/14/001.png;16f1=keymap_rp/14/002.png;16f2=keymap_rp/14/003.png;16f3=keymap_rp/14/004.png;16f4=keymap_rp/14/005.png;16f5=keymap_rp/14/006.png;16f6=keymap_rp/14/007.png;" +
        "16f7=keymap_rp/14/008.png;16f8=keymap_rp/14/009.png;16f9=keymap_rp/14/010.png;1700=keymap_rp/15/001.png;1701=keymap_rp/15/002.png;1702=keymap_rp/15/003.png;1703=keymap_rp/15/004.png;1704=keymap_rp/15/005.png;" +
        "1705=keymap_rp/15/006.png;1706=keymap_rp/15/007.png;1707=keymap_rp/15/008.png;1708=keymap_rp/15/009.png;1709=keymap_rp/15/010.png;1710=keymap_rp/16/001.png;1711=keymap_rp/16/002.png;1712=keymap_rp/16/003.png;" +
        "1713=keymap_rp/16/004.png;1714=keymap_rp/16/005.png;1715=keymap_rp/16/006.png;1716=keymap_rp/16/007.png;1717=keymap_rp/16/008.png;1718=keymap_rp/16/009.png;1719=keymap_rp/16/010.png;1720=keymap_rp/17/001.png;" +
        "1721=keymap_rp/17/002.png;1722=keymap_rp/17/003.png;1723=keymap_rp/17/004.png;1724=keymap_rp/17/005.png;1725=keymap_rp/17/006.png;1726=keymap_rp/17/007.png;1727=keymap_rp/17/008.png;1728=keymap_rp/17/009.png;" +
        "1729=keymap_rp/17/010.png;1730=keymap_rp/18/001.png;1731=keymap_rp/18/002.png;1732=keymap_rp/18/003.png;1733=keymap_rp/18/004.png;1734=keymap_rp/18/005.png;1735=keymap_rp/18/006.png;1736=keymap_rp/18/007.png;" +
        "1737=keymap_rp/18/008.png;1738=keymap_rp/18/009.png;1739=keymap_rp/18/010.png;1740=keymap_rp/19/001.png;1741=keymap_rp/19/002.png;1742=keymap_rp/19/003.png;1743=keymap_rp/19/004.png;1744=keymap_rp/19/005.png;" +
        "1745=keymap_rp/19/006.png;1746=keymap_rp/19/007.png;1747=keymap_rp/19/008.png;1748=keymap_rp/19/009.png;1749=keymap_rp/19/010.png;1750=keymap_rp/20/001.png;1751=keymap_rp/20/002.png;1752=keymap_rp/20/003.png;" +
        "1753=keymap_rp/20/004.png;1754=keymap_rp/20/005.png;1755=keymap_rp/20/006.png;1756=keymap_rp/20/007.png;1757=keymap_rp/20/008.png;1758=keymap_rp/20/009.png;1759=keymap_rp/20/010.png;1760=keymap_rp/21/001.png;" +
        "1761=keymap_rp/21/002.png;1762=keymap_rp/21/003.png;1763=keymap_rp/21/004.png;1764=keymap_rp/21/005.png;1765=keymap_rp/21/006.png;1766=keymap_rp/21/007.png;1767=keymap_rp/21/008.png;1768=keymap_rp/21/009.png;" +
        "1769=keymap_rp/21/010.png;1770=keymap_rp/22/001.png;1771=keymap_rp/22/002.png;1772=keymap_rp/22/003.png;1773=keymap_rp/22/004.png;1774=keymap_rp/22/005.png;1775=keymap_rp/22/006.png;1776=keymap_rp/22/007.png;" +
        "1777=keymap_rp/22/008.png;1778=keymap_rp/22/009.png;1779=keymap_rp/22/010.png;1780=keymap_rp/23/001.png;1781=keymap_rp/23/002.png;1782=keymap_rp/23/003.png;1783=keymap_rp/23/004.png;1784=keymap_rp/23/005.png;" +
        "1785=keymap_rp/23/006.png;1786=keymap_rp/23/007.png;1787=keymap_rp/23/008.png;1788=keymap_rp/23/009.png;1789=keymap_rp/23/010.png;1790=keymap_rp/24/001.png;1791=keymap_rp/24/002.png;1792=keymap_rp/24/003.png;" +
        "1793=keymap_rp/24/004.png;1794=keymap_rp/24/005.png;1795=keymap_rp/24/006.png;1796=keymap_rp/24/007.png;1797=keymap_rp/24/008.png;1798=keymap_rp/24/009.png;1799=keymap_rp/24/010.png;17a0=keymap_rp/25/001.png;" +
        "17a1=keymap_rp/25/002.png;17a2=keymap_rp/25/003.png;17a3=keymap_rp/25/004.png;17a4=keymap_rp/25/005.png;17a5=keymap_rp/25/006.png;17a6=keymap_rp/25/007.png;17a7=keymap_rp/25/008.png;17a8=keymap_rp/25/009.png;" +
        "17a9=keymap_rp/25/010.png;17b0=keymap_rp/26/001.png;17b1=keymap_rp/26/002.png;17b2=keymap_rp/26/003.png;17b3=keymap_rp/26/004.png;17b4=keymap_rp/26/005.png;17b5=keymap_rp/26/006.png;17b6=keymap_rp/26/007.png;" +
        "17b7=keymap_rp/26/008.png;17b8=keymap_rp/26/009.png;17b9=keymap_rp/26/010.png;17c0=keymap_rp/27/001.png;17c1=keymap_rp/27/002.png;17c2=keymap_rp/27/003.png;17c3=keymap_rp/27/004.png;17c4=keymap_rp/27/005.png;" +
        "17c5=keymap_rp/27/006.png;17c6=keymap_rp/27/007.png;17c7=keymap_rp/27/008.png;17c8=keymap_rp/27/009.png;17c9=keymap_rp/27/010.png;17d0=keymap_rp/28/001.png;17d1=keymap_rp/28/002.png;17d2=keymap_rp/28/003.png;" +
        "17d3=keymap_rp/28/004.png;17d4=keymap_rp/28/005.png;17d5=keymap_rp/28/006.png;17d6=keymap_rp/28/007.png;17d7=keymap_rp/28/008.png;17d8=keymap_rp/28/009.png;17d9=keymap_rp/28/010.png;17e0=keymap_rp/29/001.png;" +
        "17e1=keymap_rp/29/002.png;17e2=keymap_rp/29/003.png;17e3=keymap_rp/29/004.png;17e4=keymap_rp/29/005.png;17e5=keymap_rp/29/006.png;17e6=keymap_rp/29/007.png;17e7=keymap_rp/29/008.png;17e8=keymap_rp/29/009.png;" +
        "17e9=keymap_rp/29/010.png;17f0=keymap_rp/30/001.png;17f1=keymap_rp/30/002.png;17f2=keymap_rp/30/003.png;17f3=keymap_rp/30/004.png;17f4=keymap_rp/30/005.png;17f5=keymap_rp/30/006.png;17f6=keymap_rp/30/007.png;" +
        "17f7=keymap_rp/30/008.png;17f8=keymap_rp/30/009.png;17f9=keymap_rp/30/010.png;"

    // RSA keys used by fake (homebrew/backup) PKGs: PKG derived key 3 and the "fake" keyset.
    const val DK3_MODULUS =
        "d212fc335f6ddb831609628b0356273782d477853529392d526b8c4c8cfb06c1" +
        "845be7d4f7bcd24e6245cd2abbd77776453655273fb3f5f98eda4befaa59aeb3" +
        "9bea5498d206326a58312ae0d44f90b50a7decf43a9c52672d99318e0c43e682" +
        "fe0746e12e50d41f2d2f7ed908ba06b3bf2e203f4e3ffe44ffaa504357916994" +
        "49158282e40f4c8d9d2cc95b1d64bf888bd4c594e76547841ee57910fb989347" +
        "b97d8512a640982cf792bc951932ede890560d65c1aa78c62e54fd5f54a1f67e" +
        "e5e05f61c120b4b9b4330870e4df8956ed012946775f8cb8a9f51e2eb3b9bfe0" +
        "09b78d28d4a6c3b81e1f07ebb4120b95b88530fddc3913d07cdc8fedf9c9a3c1"
    const val DK3_PRIVATE_EXPONENT =
        "32d903908fbdb08f572b285e0b8db3ea5cd17ea890888cdd6a80bbb1dfc1f70d" +
        "aa32f0b77ccb88800e8b64b0be4cd60e9b8c1e2a64e1f35cd77601415e935c94" +
        "fedd4662c31b5ae2a0bc2debc3980aa7b7856970682b644ab31fcc7ddc7c26f4" +
        "77f65cf2ae5a442dd3ab16620419bafb90ffe23050896ecb56b2ebc09116925e" +
        "308eaec7945dfd35e120f8ad3ebc08bfc036749fd5bb5208fd0666f37ab304f4" +
        "75295de95faa1030b20f5a1ac12ab3fecb21ad80ec8f20091cdbc55894c29cc6" +
        "ce82653e5790bca98b06b4f072f677df9864f1ecfe372dbcae8c08811fc3c989" +
        "1ac742824b2edc8e8d73ceb1cc01d90870873c4408ec498f815ae240ff77fc0d"
    const val FAKE_MODULUS =
        "c6cf71e7e59af0d12a2c458bf92a0ec143058bc37117801dcd497dde359d259b" +
        "a0d7a0f27d6c087eaa5502682b23c644b84418eb56cf16a24803c9e74f87eb3d" +
        "30c31588bf20e79dff770cde1d241e63a94f8abf5bbe601968333bfced9f474e" +
        "5ff8eacb3d00bd6701f92c6dc6ac1364e76714f3dc52696ab9832c4230131bb2" +
        "d8a5020d79ed96b10df8cc0cdf81954f035809570e80692efeff5277ea7528a8" +
        "fbc9bebf9fbbb7798e1805e180bd50349481d353c269a2d24ccf6cf4572c104a" +
        "3ffb22fd8b97e2c95ba62bcdd61b6bdb687f4bc2a05034c005e58def2467ff93" +
        "40cf2d62a2a050b1f13aa83dfd80d1f9b80522afc8354590588ee33a7cbd3e27"
    const val FAKE_PRIVATE_EXPONENT =
        "7f76cd0ee2d4de051cc6d9a80e8dfa7bca1eaa271a40f8f1228735dddbfdeef8" +
        "c2bcbd01fb8be23e63b2b1225c56496e11be07440b9a2666d1492c8fd31bcfa4" +
        "a1b8d1fba49ed2212883098af6a00ba3d60f9b6368ccbc0c4e145b27a4a9f42b" +
        "b9b87bc0e651ad1d77d46bb9ce20d126667e5e9ea2e96b90f373b8528f441103" +
        "0c1397393d132258d5438249da6e7ca1c58ca5b009e0ce3ddff49d3c9715e26a" +
        "c72b3c509323dbba4a226644ac78bb0e1a2743b57167aff4ab48469373d042ab" +
        "9363e56c9ade5024c0237d99793f2207e0c148561bdf830912b42d456bc9c068" +
        "85999079961ad7f54d1f3783404aec3937a680927dc580c7d66ffe8a7989c6b1"
}
