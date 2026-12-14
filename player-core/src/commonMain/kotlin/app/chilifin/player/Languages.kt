package app.chilifin.player

// ISO 639-1, the corresponding ISO 639-2/T and (where different) the 639-2/B code.
// Playback comparisons must also work offline and with legacy stream tags such as ger or fre.
private val codes = listOf(
    "aaaar ababk aeave afafr akaka amamh anarg arara asasm avava ayaym azaze",
    "babak bebel bgbul bhbih bibis bmbam bnben bobodtib brbre bsbos cacat ceche",
    "chcha cocos crcre cscescze cuchu cvchv cycymwel dadan dedeuger dvdiv dzdzo eeewe",
    "elellgre eneng eoepo esspa etest eueusbaq fafasper ffful fifin fjfij fofao frfrafre",
    "fyfry gagle gdgla glglg gngrn guguj gvglv hahau heheb hihin hohmo hrhrv",
    "hthat huhun hyhyearm hzher iaina idind ieile igibo iiiii ikipk ioido isislice",
    "itita iuiku jajpn jvjav kakatgeo kgkon kikik kjkua kkkaz klkal kmkhm knkan",
    "kokor krkau kskas kukur kvkom kwcor kykir lalat lbltz lglug lilim lnlin",
    "lolao ltlit lulub lvlav mgmlg mhmah mimrimao mkmkdmac mlmal mnmon mrmar msmsamay",
    "mtmlt mymyabur nanau nbnob ndnde nenep ngndo nlnlddut nnnno nonor nrnbl nvnav",
    "nynya ococi ojoji omorm orori ososs papan pipli plpol pspus ptpor quque",
    "rmroh rnrun roronrum rurus rwkin sasan scsrd sdsnd sesme sgsag sisin skslkslo",
    "slslv smsmo snsna sosom sqsqialb srsrp ssssw stsot susun svswe swswa tatam",
    "tetel tgtgk ththa titir tktuk tltgl tntsn toton trtur tstso tttat twtwi",
    "tytah uguig ukukr ururd uzuzb veven vivie vovol wawln wowol xhxho yiyid",
    "yoyor zazha zhzhochi zuzul",
).flatMap { it.split(' ') }

internal object Languages {
    val toLong = codes.associate { it.take(2) to it.substring(2, 5) }
    val toBibliographic = codes.associate { it.take(2) to it.takeLast(3) }
    val toShort = buildMap {
        for (code in codes) {
            put(code.substring(2, 5), code.take(2))
            if (code.length > 5) put(code.substring(5), code.take(2))
        }
    }
}
