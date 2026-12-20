package space.picoagent.desk

import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.layout.offset as depth
import com.pico.spatial.ui.design.TextArea
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import ru.noties.jlatexmath.JLatexMathDrawable

// Only typeset explicit math segments. Keep commands, links and unknown syntax as readable text.
private val mathTokens=Regex("""\\\((.+?)\\\)|\\\[(.+?)\\\]|\x24\x24(.+?)\x24\x24|(?<!\\)\x24([^\x24]+)\x24""")
private val unsafe=Regex("""\\(?:(?:[gxec]?def|let|catcode|csname|write|open|read|loop|expandafter|require|providecommand)|newcommand|renewcommand|include|input|url|href|color|rule|raisebox|resizebox|scalebox|hspace|vspace|kern|begin|end|overlap|Declare|font|textcolor)""",RegexOption.IGNORE_CASE)


private val environment=Regex("""\\(?:begin|end)\{(?:aligned|cases|matrix|pmatrix|bmatrix|vmatrix|Vmatrix|smallmatrix|gathered)\}""")
private fun AnnotatedString.Builder.words(value:String){
    var pos=0
    // 链接只显示文字，地址在头显里点不了
    for(m in Regex("""\*\*([^*]+)\*\*|\x60([^\x60]+)\x60|!?\[([^\]\n]+)\]\([^()\s]+(?:\([^()]*\)[^()\s]*)?\)""").findAll(value)){
        append(value.substring(pos,m.range.first))
        if(m.groupValues[1]!="")withStyle(SpanStyle(fontWeight=FontWeight.Bold)){words(m.groupValues[1])}
        else if(m.groupValues[3]!="")withStyle(SpanStyle(color=Blue)){words(m.groupValues[3])}
        else withStyle(SpanStyle(fontFamily=FontFamily.Monospace,background=Wash,fontSize=.94.em)){append(m.groupValues[2])}
        pos=m.range.last+1
    }
    append(value.substring(pos))
}
fun inline(value:String)=buildAnnotatedString{words(value)}
@Composable fun Paragraph(line:String,size:Int=17,color:Color=Ink,heavy:Boolean=false,mod:Modifier=Modifier){
    val density=LocalDensity.current
    val pairs=remember(line,density,size){
        mathTokens.findAll(line).take(12).mapNotNull{m->
            val f=m.groupValues.drop(1).first{it.isNotEmpty()}
            if(f.length>512||unsafe.containsMatchIn(environment.replace(f,""))||f.count{it=='{'}>48)return@mapNotNull null
            val d=runCatching{JLatexMathDrawable.builder(f).color(color.toArgb()).textSize(with(density){(size+1).sp.toPx()}).padding(3).build()}.getOrNull()
            if(d!=null&&d.intrinsicWidth in 1..6500&&d.intrinsicHeight in 1..1300)m to d else null
        }.toList()
    }
    val inline=mutableMapOf<String,InlineTextContent>()
    val block=pairs.size==1&&pairs[0].first.value==line.trim()&&(line.trim().startsWith("\\[")||line.trim().startsWith("\$\$"))
    val text=buildAnnotatedString{
        var start=0
        pairs.forEachIndexed{i,(m,d)->
            words(line.substring(start,m.range.first))
            val id=i.toString()
            val w=with(density){d.intrinsicWidth.toSp()}
            val h=with(density){d.intrinsicHeight.toSp()}
            inline[id]=InlineTextContent(Placeholder(w,h,PlaceholderVerticalAlign.Center)){
                Canvas(Modifier.fillMaxSize()){
                    d.setBounds(0,0,d.intrinsicWidth,d.intrinsicHeight)
                    val canvas=drawContext.canvas.nativeCanvas
                    val token=canvas.save()
                    try{d.draw(canvas)}finally{canvas.restoreToCount(token)}
                }
            }
            appendInlineContent(id,m.value);start=m.range.last+1
        }
        words(line.substring(start))
    }
    val style=TextStyle(color=color,fontSize=size.sp,lineHeight=(size*1.6f).sp,fontWeight=if(heavy)FontWeight.Bold else FontWeight.Normal,
        lineHeightStyle=LineHeightStyle(LineHeightStyle.Alignment.Center,LineHeightStyle.Trim.None))
    if(block)Box(mod.fillMaxWidth().background(Wash,RoundedCornerShape(18.dp)).padding(20.dp,14.dp),contentAlignment=Alignment.Center){
        BasicText(text,Modifier.horizontalScroll(rememberScrollState()),style=style,inlineContent=inline)
    }else BasicText(text,mod,style=style,inlineContent=inline)
}
